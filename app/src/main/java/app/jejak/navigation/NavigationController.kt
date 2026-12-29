package app.jejak.navigation

import android.app.Application
import app.jejak.data.JejakStore
import app.jejak.data.LatLon
import app.jejak.data.LocationFix
import app.jejak.data.MapServices
import app.jejak.data.NavigationEngine
import app.jejak.data.NavigationUiState
import app.jejak.data.OffRouteGuard
import app.jejak.data.PlaceResult
import app.jejak.data.RouteInfo
import app.jejak.data.TollEngine
import app.jejak.data.TrackPoint
import app.jejak.location.LocationController
import app.jejak.service.AutoTrackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Process-wide live navigation. Owns the guidance state so both the phone UI
 * (MapScreen) and the Android Auto surface renderer see the same real route,
 * real GPS position, next maneuver, rerouting and arrival state.
 */
class NavigationController(
    private val app: Application,
    private val services: MapServices,
    private val location: LocationController,
    private val activeTrip: () -> app.jejak.data.ActiveTrip?,
    private val store: JejakStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<NavigationUiState?>(null)
    val state: StateFlow<NavigationUiState?> = _state.asStateFlow()

    private var previousTraveledM: Double? = null
    private var lastFixKey: String? = null
    private var lastRerouteAt = 0L
    private var rerouteJob: Job? = null
    private val offRouteGuard = OffRouteGuard()

    init {
        scope.launch {
            combine(_state, location.fix) { nav, fix -> nav to fix }
                .collect { (nav, fix) -> if (nav != null) evaluate(nav, fix) }
        }
        // Flazz deductions come from the gate meter on the recorded track (JejakStore), with or
        // without guidance; navigation only shows them and marks the gate as paid.
        scope.launch {
            store.tollEvents.collect { event ->
                _state.update { cur ->
                    cur?.copy(
                        lastTollEvent = event,
                        paidTollKeys = cur.paidTollKeys +
                            cur.tollRoute.segments.filter { it.id == "gate-${event.plazaId}" }.map { it.paymentKey },
                    )
                }
            }
        }
    }

    fun start(destination: PlaceResult, route: RouteInfo, from: LatLon? = null) {
        rerouteJob?.cancel()
        previousTraveledM = null
        lastFixKey = null
        lastRerouteAt = 0L
        offRouteGuard.reset()
        val start = from ?: location.fix.value?.let { LatLon(it.lat, it.lon) } ?: activePoint()
        val accuracy = location.fix.value?.accuracyM
            ?: activeTrip()?.lastPoint?.accuracyM ?: 0f
        val progress = start?.let { NavigationEngine.evaluate(route, it, null, accuracy) }
        previousTraveledM = progress?.takeIf { !it.offRoute }?.traveledM
        val startedAt = System.currentTimeMillis()
        _state.value = NavigationUiState(
            destination = destination,
            route = route,
            startedAt = startedAt,
            // The route starts on the nearest road, which may be a parking lot away: only later
            // fixes decide whether the driver really left it.
            progress = progress?.copy(offRoute = false),
            speedKmh = activeTrip()?.currentSpeedKmh ?: 0.0,
            tollRoute = TollEngine.analyze(route, store.profile.value.tollRatePerKmRp),
        )
        location.acquire(OWNER_NAV)
        AutoTrackService.setDestination(app, destination.name)
    }

    /** Ends guidance only. Automatic trip recording keeps running on its own. */
    fun finish() {
        if (_state.value == null) return
        rerouteJob?.cancel()
        _state.value = null
        location.release(OWNER_NAV)
        previousTraveledM = null
        lastFixKey = null
        offRouteGuard.reset()
        // Otherwise the next trip recorded later would still be named after this abandoned destination.
        AutoTrackService.clearDestination(app)
    }

    fun retryReroute() {
        lastRerouteAt = 0L
        val point = currentPoint()
        if (point != null) maybeReroute(point)
    }

    private fun activePoint(): LatLon? = activeTrip()?.lastPoint?.let { LatLon(it.lat, it.lon) }

    private fun currentPoint(): LatLon? {
        val now = System.currentTimeMillis()
        val fix = location.fix.value
        return if (fix != null && now - fix.timeMs <= 20_000L) {
            LatLon(fix.lat, fix.lon)
        } else {
            activePoint()
        }
    }

    private fun evaluate(nav: NavigationUiState, fix: LocationFix?) {
        val now = System.currentTimeMillis()
        val active = activeTrip()
        val useFix = fix != null && now - fix.timeMs <= 20_000L
        val lat: Double
        val lon: Double
        val accuracy: Float
        if (useFix && fix != null) {
            lat = fix.lat
            lon = fix.lon
            accuracy = fix.accuracyM
        } else {
            val last: TrackPoint = active?.lastPoint ?: fix?.let { TrackPoint(it.lat, it.lon, it.timeMs, 0.0, it.accuracyM) } ?: return
            lat = last.lat
            lon = last.lon
            accuracy = last.accuracyM
        }
        val key = "${Math.round(lat * 1e5)},${Math.round(lon * 1e5)},${nav.route.points.size},${Math.round(nav.route.distanceM)},${nav.reroutes}"
        if (key == lastFixKey) {
            val speed = active?.currentSpeedKmh ?: 0.0
            if (nav.speedKmh != speed) _state.update { it?.copy(speedKmh = speed) }
            return
        }
        lastFixKey = key
        val raw = NavigationEngine.evaluate(nav.route, LatLon(lat, lon), previousTraveledM, accuracy, now) ?: return
        // Only trusted fixes move the progress: a 100 m network fix can land far ahead on the route.
        val trusted = !raw.offRoute && accuracy <= OffRouteGuard.MAX_TRUSTED_ACCURACY_M
        if (trusted) previousTraveledM = raw.traveledM
        // One stray fix far from the road is GPS noise, not a wrong turn: only several trusted
        // fixes in a row count as leaving the route (and trigger a reroute).
        val confirmed = !raw.arrived && offRouteGuard.update(raw.offRoute, raw.distanceToRouteM, accuracy, now)
        val progress = if (raw.offRoute == confirmed) raw else raw.copy(offRoute = confirmed)
        _state.update { cur ->
            cur?.copy(
                progress = progress,
                speedKmh = active?.currentSpeedKmh ?: cur.speedKmh,
            )
        }
        if (confirmed) maybeReroute(LatLon(lat, lon))
    }

    private fun maybeReroute(from: LatLon) {
        val nav = _state.value ?: return
        if (nav.rerouting || nav.progress?.arrived == true) return
        val now = System.currentTimeMillis()
        if (now - lastRerouteAt < REROUTE_COOLDOWN_MS) return
        lastRerouteAt = now
        rerouteJob?.cancel()
        _state.update { it?.copy(rerouting = true, rerouteError = null) }
        rerouteJob = scope.launch {
            val dest = nav.destination
            runCatching { services.route(from, LatLon(dest.lat, dest.lon)) }
                .onSuccess { info ->
                    if (info == null) {
                        _state.update { it?.copy(rerouting = false, rerouteError = "Rute baru tidak ditemukan") }
                    } else {
                        previousTraveledM = null
                        lastFixKey = null
                        offRouteGuard.reset()
                        val p = NavigationEngine.evaluate(info, from, null)?.let { it.copy(offRoute = false) }
                        previousTraveledM = p?.traveledM
                        _state.update {
                            it?.copy(
                                route = info,
                                rerouting = false,
                                rerouteError = null,
                                reroutes = it.reroutes + 1,
                                progress = p,
                                tollRoute = TollEngine.analyze(info, store.profile.value.tollRatePerKmRp),
                            )
                        }
                    }
                }
                .onFailure {
                    _state.update { it?.copy(rerouting = false, rerouteError = "Gagal menghitung rute baru — periksa koneksi") }
                }
        }
    }

    companion object {
        private const val OWNER_NAV = "navigation"
        private const val REROUTE_COOLDOWN_MS = 8_000L
    }
}

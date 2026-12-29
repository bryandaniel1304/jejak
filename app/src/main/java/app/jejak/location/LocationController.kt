package app.jejak.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import app.jejak.data.LocationFix
import app.jejak.data.MapServices
import app.jejak.data.FixFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.cos

/** Real device location for the map dot and "Kamu di" card. Never simulated. */
class LocationController(
    private val app: Application,
    private val services: MapServices,
) {
    private val lm = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _fix = MutableStateFlow<LocationFix?>(null)
    val fix: StateFlow<LocationFix?> = _fix.asStateFlow()

    private val _place = MutableStateFlow<String?>(null)
    val place: StateFlow<String?> = _place.asStateFlow()

    private val _servicesEnabled = MutableStateFlow(true)
    val servicesEnabled: StateFlow<Boolean> = _servicesEnabled.asStateFlow()

    private val owners = mutableSetOf<String>()
    private var listening = false
    private val filter = FixFilter()
    private var lastGeoLat = Double.NaN
    private var lastGeoLon = Double.NaN
    private var lastGeoAt = 0L
    private var geoJob: Job? = null

    private val listener = LocationListener { location -> onLocation(location) }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * "Allow all the time". Without it Android may stop delivering location once Jejak no longer
     * counts as in use (no visible screen and no location service running), for example with the
     * phone locked in the car.
     */
    fun hasBackgroundPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun acquire(owner: String) {
        owners += owner
        refreshStatus()
        ensureStarted()
    }

    fun release(owner: String) {
        owners -= owner
        if (owners.isEmpty()) stopListening()
    }

    /** Call after returning from permission dialog or settings. */
    fun refreshNow() {
        refreshStatus()
        if (owners.isNotEmpty()) {
            // Probe last-known immediately: a fresh fix should show without waiting.
            ensureStarted()
            readLastKnown()
        }
    }

    fun refreshStatus() {
        _servicesEnabled.value = runCatching { LocationManagerCompat.isLocationEnabled(lm) }.getOrDefault(true)
        if (!_servicesEnabled.value) stopListening()
    }

    private fun providerNames(): List<String> {
        val enabled = runCatching { lm.getProviders(true) }.getOrDefault(emptyList())
        val out = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && enabled.contains("fused")) out += "fused"
        if (enabled.contains(LocationManager.GPS_PROVIDER)) out += LocationManager.GPS_PROVIDER
        if (enabled.contains(LocationManager.NETWORK_PROVIDER)) out += LocationManager.NETWORK_PROVIDER
        return out
    }

    @SuppressLint("MissingPermission")
    private fun ensureStarted() {
        if (!hasPermission()) return
        if (!_servicesEnabled.value) return
        if (listening) return
        val providers = providerNames()
        if (providers.isEmpty()) return
        var registered = false
        providers.forEach { p ->
            runCatching {
                lm.requestLocationUpdates(p, 1_000L, 0f, listener, Looper.getMainLooper())
                registered = true
            }
        }
        listening = registered
        readLastKnown()
    }

    @SuppressLint("MissingPermission")
    private fun readLastKnown() {
        if (!hasPermission()) return
        // Oldest first, so the newest usable last-known fix ends up as the live one.
        providerNames()
            .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .sortedBy { toFix(it).timeMs }
            .forEach { onLocation(it) }
    }

    private fun stopListening() {
        if (!listening) return
        runCatching { lm.removeUpdates(listener) }
        listening = false
        filter.reset()
    }

    private fun onLocation(location: Location) {
        val fix = toFix(location)
        if (System.currentTimeMillis() - fix.timeMs > MAX_LAST_KNOWN_AGE_MS) return
        // gps, fused and network all report: drop stray network fixes and jumps, so the
        // position (and navigation's "off route" check) does not zig-zag.
        val speedKmh = if (location.hasSpeed()) location.speed * 3.6 else 0.0
        val trusted = filter.accept(
            FixFilter.Fix(fix.lat, fix.lon, fix.timeMs, fix.accuracyM, speedKmh, location.provider.orEmpty()),
        )
        if (trusted) onFix(fix)
    }

    private fun toFix(loc: Location): LocationFix {
        val now = System.currentTimeMillis()
        val age = if (loc.elapsedRealtimeNanos > 0L) {
            ((SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000L).coerceAtLeast(0L)
        } else {
            (now - loc.time).coerceAtLeast(0L)
        }
        return LocationFix(
            lat = loc.latitude,
            lon = loc.longitude,
            accuracyM = if (loc.hasAccuracy()) loc.accuracy else 999f,
            timeMs = now - age,
        )
    }

    private fun onFix(candidate: LocationFix) {
        val now = System.currentTimeMillis()
        if (now - candidate.timeMs > MAX_LAST_KNOWN_AGE_MS) return
        // FixFilter only lets newer, trusted fixes through: the newest one is the position.
        _fix.value = candidate
        maybeGeocode(candidate)
    }

    private fun maybeGeocode(fix: LocationFix) {
        val now = System.currentTimeMillis()
        val moved = if (lastGeoLat.isNaN()) Double.MAX_VALUE else distanceM(lastGeoLat, lastGeoLon, fix.lat, fix.lon)
        val stale = now - lastGeoAt > GEO_REFRESH_MS
        if (_place.value != null && moved < 500.0 && !stale) return
        if (geoJob?.isActive == true) return
        // Failed lookups are throttled too, so Nominatim is not hammered.
        if (now - lastGeoAt < 15_000L && _place.value == null) return
        lastGeoLat = fix.lat
        lastGeoLon = fix.lon
        lastGeoAt = now
        geoJob = scope.launch {
            val name = services.reverse(fix.lat, fix.lon)
            if (!name.isNullOrBlank()) _place.value = name
        }
    }

    private fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
        return 2 * 6_371_008.8 * kotlin.math.asin(kotlin.math.sqrt(a.coerceIn(0.0, 1.0)))
    }

    companion object {
        const val MAX_LAST_KNOWN_AGE_MS = 30 * 60 * 1000L
        const val GEO_REFRESH_MS = 5 * 60 * 1000L
    }
}

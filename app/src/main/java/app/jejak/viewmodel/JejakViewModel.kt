package app.jejak.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.jejak.JejakApp
import app.jejak.data.BackupBundle
import app.jejak.data.CarProfile
import app.jejak.data.DEFAULT_CAR_ID
import app.jejak.data.DepartureReminder
import app.jejak.data.Expense
import app.jejak.data.FavoritePlace
import app.jejak.data.FlazzScan
import app.jejak.data.FlazzTx
import app.jejak.data.KIND_SPEND
import app.jejak.data.KIND_TOPUP
import app.jejak.data.LatLon
import app.jejak.data.MapServices
import app.jejak.data.PlaceResult
import app.jejak.data.RouteInfo
import app.jejak.data.formatCoords
import app.jejak.data.formatTime
import app.jejak.location.LocationController
import app.jejak.service.AutoTrackService
import app.jejak.service.DepartureStore
import app.jejak.service.AutoTrackState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class SearchUiState(
    val query: String = "",
    val results: List<PlaceResult> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val searched: Boolean = false,
)

data class RouteUiState(
    val destination: PlaceResult? = null,
    val from: LatLon? = null,
    /** Currently selected route (used for navigation). */
    val info: RouteInfo? = null,
    /** All options returned by Google Routes (primary + alternatives). */
    val alternatives: List<RouteInfo> = emptyList(),
    val selectedIndex: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
)

class JejakViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as JejakApp
    private val store = app.store
    private val services: MapServices = app.services
    val location: LocationController = app.location

    val trips = store.trips
    val active = store.active
    /** Flazz deductions from the toll-gate meter. */
    val tollEvents = store.tollEvents
    val expenses = store.expenses
    val flazz = store.flazz
    val flazzScans = store.flazzScans
    val favorites = store.favorites
    val parkingPlaces = store.parkingPlaces
    val profile = store.profile
    val profiles = store.profiles
    val loaded = store.loaded
    val navigation = app.navigation.state
    val aaConnected = AutoTrackState.aaConnected
    val autoTrackManual = AutoTrackState.manualEnabled

    init {
        // Always-on automatic tracking: starts with the app, survives leaving the app.
        AutoTrackService.ensureRunning(app)
    }

    private val _search = MutableStateFlow(SearchUiState())
    val search: StateFlow<SearchUiState> = _search.asStateFlow()

    private val _route = MutableStateFlow(RouteUiState())
    val route: StateFlow<RouteUiState> = _route.asStateFlow()

    private val _picked = MutableStateFlow<PlaceResult?>(null)
    val picked: StateFlow<PlaceResult?> = _picked.asStateFlow()

    private var searchJob: Job? = null
    private var routeJob: Job? = null

    // ------------------------------------------------------------ automatic tracking

    /** Keeps the auto-track service alive (called again whenever HOME/Map resume). */
    fun ensureAutoTrack() = AutoTrackService.ensureRunning(app)

    /** Manual auto-track switch. Tracking is still gated by Android Auto connection. */
    fun setAutoTrackEnabled(enabled: Boolean) = AutoTrackService.setManualEnabled(app, enabled)

    // ------------------------------------------------------------ live navigation

    /**
     * Starts turn-by-turn guidance on the planned route. Recording is already
     * automatic; the trip being recorded simply gets linked to this destination.
     */
    fun startNavigation(dest: PlaceResult): Boolean {
        val info = _route.value.info ?: return false
        val from = location.fix.value?.point ?: _route.value.from
        app.navigation.start(destination = dest, route = info, from = from)
        routeJob?.cancel()
        _route.value = RouteUiState()
        _picked.value = null
        _search.value = SearchUiState()
        return true
    }

    /** Ends guidance. Automatic trip tracking keeps running in the background. */
    fun finishNavigation() = app.navigation.finish()

    fun retryReroute() = app.navigation.retryReroute()

    // ------------------------------------------------------------ place search

    fun onSearchQueryChange(query: String) {
        _search.update { it.copy(query = query) }
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _search.update { it.copy(results = emptyList(), loading = false, error = null, searched = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(450L)
            _search.update { it.copy(loading = true, error = null) }
            val near = location.fix.value?.point
            runCatching { services.searchPlaces(query, near) }
                .onSuccess { results ->
                    _search.update {
                        it.copy(
                            results = results,
                            loading = false,
                            searched = true,
                            error = if (results.isEmpty()) "Tempat tidak ditemukan di Google Maps." else null,
                        )
                    }
                }
                .onFailure {
                    _search.update {
                        it.copy(
                            results = emptyList(),
                            loading = false,
                            searched = true,
                            error = "Pencarian gagal — periksa koneksi internet.",
                        )
                    }
                }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _search.value = SearchUiState()
    }

    /** User tapped a search result: like a maps app, immediately plan the route there. */
    fun pickPlace(place: PlaceResult) {
        _picked.value = place
        _search.update { it.copy(query = place.name, results = emptyList(), loading = false, error = null, searched = false) }
        planRoute(place)
    }

    /** Long-press on the map: reverse geocode the real tapped point. */
    fun pickPoint(lat: Double, lon: Double) {
        val provisional = PlaceResult(
            name = "Titik di peta",
            detail = formatCoords(lat, lon),
            lat = lat,
            lon = lon,
        )
        _picked.value = provisional
        _route.value = RouteUiState()
        viewModelScope.launch {
            val name = runCatching { services.reverse(lat, lon) }.getOrNull()
            if (_picked.value?.lat == lat && _picked.value?.lon == lon) {
                _picked.value = provisional.copy(name = name ?: "Titik di peta")
            }
        }
    }

    fun clearPicked() {
        routeJob?.cancel()
        _picked.value = null
        _route.value = RouteUiState()
        _search.update { it.copy(query = "", results = emptyList(), error = null, loading = false, searched = false) }
    }

    // ------------------------------------------------------------ routing

    fun planRoute(to: PlaceResult) {
        val from = location.fix.value?.point
        if (from == null) {
            _route.value = RouteUiState(
                destination = to,
                loading = false,
                error = "Lokasi kamu belum tersedia. Pastikan izin lokasi & GPS aktif, lalu coba lagi.",
            )
            return
        }
        requestRoute(from, to)
    }

    fun retryRoute() {
        val dest = _route.value.destination ?: return
        planRoute(dest)
    }

    private fun requestRoute(from: LatLon, to: PlaceResult) {
        routeJob?.cancel()
        _route.value = RouteUiState(destination = to, from = from, loading = true)
        routeJob = viewModelScope.launch {
            runCatching { services.routes(from, LatLon(to.lat, to.lon)) }
                .onSuccess { list ->
                    if (list.isEmpty()) {
                        _route.update {
                            it.copy(loading = false, error = "Rute tidak ditemukan oleh Google Routes. Coba tempat lain.")
                        }
                    } else {
                        // Preselect the fastest option; the user can pick any alternative on the map/sheet.
                        val fastestIndex = list.indices.minByOrNull { list[it].durationS } ?: 0
                        _route.update {
                            it.copy(
                                info = list[fastestIndex],
                                alternatives = list,
                                selectedIndex = fastestIndex,
                                loading = false,
                                error = null,
                            )
                        }
                    }
                }
                .onFailure {
                    _route.update {
                        it.copy(loading = false, error = "Gagal memuat rute — periksa koneksi internet.")
                    }
                }
        }
    }

    /** User picked another route option in the route sheet. */
    fun selectRoute(index: Int) {
        val current = _route.value
        if (index !in current.alternatives.indices) return
        _route.update { it.copy(selectedIndex = index, info = current.alternatives[index]) }
    }

    fun clearRoute() {
        routeJob?.cancel()
        _route.value = RouteUiState()
    }


    // ------------------------------------------------------------ expenses

    fun addExpense(
        amountRp: Long,
        category: String,
        note: String,
        tripId: String?,
        liters: Double = 0.0,
        odometerKm: Double = 0.0,
        kwh: Double = 0.0,
        batteryStartPct: Int = -1,
        batteryEndPct: Int = -1,
        vehicleId: String? = null,
    ) {
        if (amountRp <= 0L) return
        store.addExpense(
            Expense(
                id = UUID.randomUUID().toString(),
                timeMs = System.currentTimeMillis(),
                amountRp = amountRp,
                category = category,
                note = note.trim(),
                tripId = tripId?.takeIf { it.isNotBlank() },
                liters = if (liters > 0.0) liters else 0.0,
                odometerKm = if (odometerKm > 0.0) odometerKm else 0.0,
                vehicleId = vehicleId?.takeIf { it.isNotBlank() } ?: profile.value.id.ifBlank { DEFAULT_CAR_ID },
                kwh = if (kwh > 0.0) kwh else 0.0,
                batteryStartPct = batteryStartPct.takeIf { it in 0..100 } ?: -1,
                batteryEndPct = batteryEndPct.takeIf { it in 0..100 } ?: -1,
            )
        )
    }

    // ------------------------------------------------------------ favourite places & routines

    fun addFavorite(place: PlaceResult) {
        val now = System.currentTimeMillis()
        store.addFavorite(
            FavoritePlace(
                id = UUID.randomUUID().toString(),
                name = place.name.take(60),
                address = place.detail.take(120),
                lat = place.lat,
                lon = place.lon,
                createdAt = now,
            )
        )
    }

    fun removeFavorite(id: String) = store.removeFavorite(id)

    /** One-tap route to a saved favourite: puts it on the map and requests Google routes. */
    fun routeToFavorite(fav: FavoritePlace) {
        val place = PlaceResult(name = fav.name, detail = fav.address, lat = fav.lat, lon = fav.lon)
        _picked.value = place
        planRoute(place)
    }

    fun addDepartureReminder(reminder: DepartureReminder) = DepartureStore.add(app, reminder)

    // ------------------------------------------------------------ backup & restore

    fun exportData(): BackupBundle = store.exportBundle()

    fun restoreData(bundle: BackupBundle) = store.restoreBundle(bundle)

    /** Saves/updates a car profile (multi-vehicle); the saved vehicle becomes active. */
    fun saveCarProfile(profile: CarProfile) = store.saveProfile(profile.copy(updatedAt = System.currentTimeMillis()))

    fun selectVehicle(id: String) = store.selectVehicle(id)

    fun setTripVehicle(tripId: String, vehicleId: String) = store.setTripVehicle(tripId, vehicleId)

    fun deleteVehicle(id: String) = store.deleteVehicle(id)

    fun deleteExpense(id: String) = store.deleteExpense(id)

    // ------------------------------------------------------------ flazz

    suspend fun missedTolls(vehicleId: String): List<app.jejak.data.TollCharge> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { store.missedTolls(vehicleId) }

    fun closeFlazzCheck(vehicleId: String, actualRp: Long, topUpRp: Long, missed: List<app.jejak.data.TollCharge>) =
        store.closeFlazzCheck(vehicleId, actualRp, topUpRp, missed, System.currentTimeMillis())

    fun saveParkingPlace(place: app.jejak.data.ParkingPlace, chargeStay: app.jejak.data.ParkingStay?) =
        store.saveParkingPlace(place, chargeStay)

    fun addFlazzTopUp(amountRp: Long, note: String, vehicleId: String) {
        if (amountRp <= 0L) return
        store.addFlazz(
            FlazzTx(
                id = UUID.randomUUID().toString(),
                timeMs = System.currentTimeMillis(),
                kind = KIND_TOPUP,
                amountRp = amountRp,
                note = note.trim(),
                vehicleId = vehicleId,
            )
        )
    }

    /** Automatically records a real NFC card scan with its exact date/time. */
    fun recordFlazzScan(uidSuffix: String, timeMs: Long = System.currentTimeMillis()) {
        store.addFlazzScan(
            FlazzScan(
                id = UUID.randomUUID().toString(),
                timeMs = timeMs,
                uid = uidSuffix.ifBlank { "????" },
            )
        )
    }

    fun addFlazzSpend(
        amountRp: Long,
        category: String,
        note: String,
        tripId: String?,
        vehicleId: String,
        timeMs: Long = System.currentTimeMillis(),
    ) {
        if (amountRp <= 0L) return
        val now = timeMs
        val txId = UUID.randomUUID().toString()
        val expenseId = UUID.randomUUID().toString()
        val tid = tripId?.takeIf { it.isNotBlank() }
        val cleanNote = note.trim()
        store.addFlazz(
            tx = FlazzTx(
                id = txId,
                timeMs = now,
                kind = KIND_SPEND,
                amountRp = amountRp,
                category = category,
                note = cleanNote,
                tripId = tid,
                expenseId = expenseId,
                vehicleId = vehicleId,
            ),
            linkedExpense = Expense(
                id = expenseId,
                timeMs = now,
                amountRp = amountRp,
                category = "Flazz",
                note = listOf("Flazz · $category", cleanNote).filter { it.isNotBlank() }.joinToString(" — "),
                tripId = tid,
                fromFlazz = true,
                vehicleId = vehicleId,
            ),
        )
    }

    fun deleteFlazz(id: String) = store.deleteFlazz(id)

    // ------------------------------------------------------------ trips

    fun deleteTrip(id: String) = store.deleteTrip(id)

    fun setTripNote(id: String, note: String) = store.setTripNote(id, note.trim())

    fun setTripTag(id: String, tag: String) = store.setTripTag(id, tag)

    fun saveTripReceipt(id: String, bytes: ByteArray) = store.saveTripReceipt(id, bytes)

    fun clearTripReceipt(id: String) = store.clearTripReceipt(id)

    fun tripReceiptFile(trip: app.jejak.data.Trip): java.io.File? = store.receiptFile(trip)

    /** Human label for a trip used in the expense trip picker. */
    fun tripLabel(startedAt: Long, from: String?, to: String?): String {
        val a = from?.substringBefore(",")?.trim().orEmpty()
        val b = to?.substringBefore(",")?.trim().orEmpty()
        val route = when {
            a.isNotBlank() && b.isNotBlank() && a != b -> "$a → $b"
            b.isNotBlank() -> b
            a.isNotBlank() -> a
            else -> "Perjalanan"
        }
        return "${formatTime(startedAt)} · $route"
    }

    /** "Kamu di" fallback text when the geocoder has not answered yet. */
    fun coordsLabel(lat: Double, lon: Double): String = formatCoords(lat, lon)
}

package app.jejak.car

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.car.app.versioning.CarAppApiLevels
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import app.jejak.JejakApp
import app.jejak.data.LatLon
import app.jejak.data.PlaceResult
import app.jejak.data.formatDistance
import app.jejak.data.haversineM
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Destination search on the car screen. Typing uses the car's keyboard, which Android Auto
 * only allows while parked; favorites and recent destinations are listed before anything is
 * typed so a destination can still be picked with one tap while driving. Picking a place
 * plans the fastest route with the same services as the phone app and starts guidance.
 */
class JejakCarSearchScreen(carContext: CarContext) : Screen(carContext) {
    private val app = carContext.applicationContext as JejakApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var query = ""
    private var results: List<PlaceResult> = emptyList()
    private var routing = false
    private var message: String? = null
    private var searchJob: Job? = null

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                scope.cancel()
            }
        })
    }

    override fun onGetTemplate(): Template {
        val builder = SearchTemplate.Builder(object : SearchTemplate.SearchCallback {
            override fun onSearchTextChanged(searchText: String) = onQuery(searchText, SEARCH_DEBOUNCE_MS)

            override fun onSearchSubmitted(searchText: String) = onQuery(searchText, 0L)
        })
            .setHeaderAction(Action.BACK)
            .setSearchHint("Cari tujuan")
            .setShowKeyboardByDefault(true)
        if (query.isNotEmpty()) builder.setInitialSearchText(query)
        // SearchTemplate takes either a loading state or a list, never both. While typing the
        // previous results stay up (switching to loading could close the car keyboard mid-word);
        // loading is shown only while the route is being planned.
        if (routing) builder.setLoading(true) else builder.setItemList(buildList())
        return builder.build()
    }

    private fun onQuery(text: String, debounceMs: Long) {
        val trimmed = text.trim()
        if (trimmed == query.trim() && debounceMs > 0L) return
        query = text
        searchJob?.cancel()
        message = null
        if (trimmed.length < MIN_QUERY) {
            results = emptyList()
            refresh()
            return
        }
        searchJob = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            val near = currentPoint()
            val found = runCatching { app.services.searchPlaces(trimmed, near) }
            found.onSuccess { list ->
                results = list
                message = if (list.isEmpty()) "Tempat \"$trimmed\" tidak ditemukan" else null
            }.onFailure {
                results = emptyList()
                message = "Pencarian gagal. Periksa koneksi internet HP."
            }
            refresh()
        }
    }

    private fun buildList(): ItemList {
        val limit = listLimit()
        val list = ItemList.Builder()
        val from = currentPoint()
        val rows: List<Pair<PlaceResult, String?>> = if (query.trim().length >= MIN_QUERY) {
            results.take(limit).map { it to null }
        } else {
            CarDestinations.suggestions(app.store.favorites.value, app.store.trips.value, limit).map {
                it.place to if (it.source == CarDestinations.Source.FAVORITE) "Favorit" else "Terakhir"
            }
        }
        rows.forEach { (place, label) ->
            val details = listOfNotNull(
                label,
                from?.let { formatDistance(haversineM(it, LatLon(place.lat, place.lon))) },
                place.detail.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            val row = Row.Builder()
                .setTitle(place.name.ifBlank { "Tanpa nama" })
                .setOnClickListener { choose(place) }
            if (details.isNotBlank()) row.addText(details)
            list.addItem(row.build())
        }
        if (rows.isEmpty()) {
            list.setNoItemsMessage(
                message ?: if (query.trim().length >= MIN_QUERY) "Tidak ada hasil" else "Ketik nama tempat tujuan"
            )
        }
        return list.build()
    }

    private fun choose(place: PlaceResult) {
        if (routing) return
        val from = currentPoint()
        if (from == null) {
            CarToast.makeText(carContext, "Lokasi kamu belum tersedia, tunggu sinyal GPS", CarToast.LENGTH_LONG).show()
            return
        }
        routing = true
        refresh()
        scope.launch {
            val routes = runCatching { app.services.routes(from, LatLon(place.lat, place.lon)) }.getOrDefault(emptyList())
            val fastest = routes.minByOrNull { it.durationS }
            if (fastest == null) {
                routing = false
                CarToast.makeText(carContext, "Rute ke ${place.name} tidak ditemukan", CarToast.LENGTH_LONG).show()
                refresh()
                return@launch
            }
            app.navigation.start(destination = place, route = fastest, from = from)
            routing = false
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) screenManager.pop()
        }
    }

    /** Same rule as navigation: a fix up to 2 minutes old, else the trip being recorded. */
    private fun currentPoint(): LatLon? {
        val fix = app.location.fix.value
        if (fix != null && System.currentTimeMillis() - fix.timeMs <= FIX_MAX_AGE_MS) return fix.point
        return app.store.active.value?.lastPoint?.let { LatLon(it.lat, it.lon) } ?: fix?.point
    }

    private fun listLimit(): Int {
        if (carContext.carAppApiLevel < CarAppApiLevels.LEVEL_2) return DEFAULT_LIST_LIMIT
        return runCatching {
            carContext.getCarService(ConstraintManager::class.java)
                .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
        }.getOrDefault(DEFAULT_LIST_LIMIT).coerceIn(1, MAX_LIST_LIMIT)
    }

    private fun refresh() {
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) runCatching { invalidate() }
    }

    companion object {
        private const val MIN_QUERY = 2
        private const val SEARCH_DEBOUNCE_MS = 600L
        private const val FIX_MAX_AGE_MS = 2 * 60 * 1000L
        private const val DEFAULT_LIST_LIMIT = 6
        private const val MAX_LIST_LIMIT = 12
    }
}

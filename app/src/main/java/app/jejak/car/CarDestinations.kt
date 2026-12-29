package app.jejak.car

import app.jejak.data.FavoritePlace
import app.jejak.data.LatLon
import app.jejak.data.PlaceResult
import app.jejak.data.Trip
import app.jejak.data.haversineM

/**
 * Destinations offered on the car search screen before anything is typed, so a place can be
 * picked with one tap (Android Auto locks the keyboard while the car is moving).
 */
object CarDestinations {
    enum class Source { FAVORITE, RECENT }

    data class Suggestion(val place: PlaceResult, val source: Source)

    /** Two suggestions closer than this are the same place. */
    const val SAME_PLACE_M = 150.0

    /**
     * Favorites first (newest first, as the store keeps them), then where recent finished trips
     * ended, newest first. A trip's name is the destination it navigated to, else the place
     * name recorded at its end. Duplicates by name or by position are dropped.
     */
    fun suggestions(favorites: List<FavoritePlace>, trips: List<Trip>, limit: Int): List<Suggestion> {
        if (limit <= 0) return emptyList()
        val out = mutableListOf<Suggestion>()
        fun addIfNew(place: PlaceResult, source: Source) {
            if (out.size >= limit) return
            val name = place.name.trim()
            if (name.isEmpty()) return
            val here = LatLon(place.lat, place.lon)
            val duplicate = out.any {
                it.place.name.trim().equals(name, ignoreCase = true) ||
                    haversineM(LatLon(it.place.lat, it.place.lon), here) < SAME_PLACE_M
            }
            if (!duplicate) out += Suggestion(place, source)
        }
        favorites.forEach { f ->
            addIfNew(PlaceResult(name = f.name, detail = f.address, lat = f.lat, lon = f.lon), Source.FAVORITE)
        }
        trips.asSequence()
            .filter { it.isFinished && it.points.isNotEmpty() }
            .sortedByDescending { it.endedAt }
            .forEach { t ->
                val end = t.points.last()
                val name = t.destinationName?.takeIf { it.isNotBlank() } ?: t.endName?.takeIf { it.isNotBlank() }
                if (name != null) {
                    addIfNew(PlaceResult(name = name, detail = t.endName.orEmpty().takeIf { it != name }.orEmpty(), lat = end.lat, lon = end.lon), Source.RECENT)
                }
            }
        return out
    }
}

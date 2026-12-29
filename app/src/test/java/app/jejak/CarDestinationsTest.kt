package app.jejak

import app.jejak.car.CarDestinations
import app.jejak.data.FavoritePlace
import app.jejak.data.TrackPoint
import app.jejak.data.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarDestinationsTest {

    private fun trip(id: String, endedAt: Long, lat: Double, lon: Double, dest: String? = null, end: String? = null) = Trip(
        id = id,
        startedAt = endedAt - 600_000L,
        endedAt = endedAt,
        points = listOf(TrackPoint(lat = lat - 0.05, lon = lon, t = endedAt - 600_000L), TrackPoint(lat = lat, lon = lon, t = endedAt)),
        destinationName = dest,
        endName = end,
    )

    private val home = FavoritePlace(id = "f1", name = "Rumah", address = "Karawaci", lat = -6.2250, lon = 106.6000)
    private val office = FavoritePlace(id = "f2", name = "Kantor", address = "Alam Sutera", lat = -6.2400, lon = 106.6520)

    @Test
    fun favoritesComeFirstThenNewestRecentTrips() {
        val trips = listOf(
            trip("old", endedAt = 1_000_000L, lat = -6.30, lon = 106.70, end = "Supermal Karawaci"),
            trip("new", endedAt = 9_000_000L, lat = -6.20, lon = 106.80, dest = "Bandara Soekarno-Hatta"),
        )
        val s = CarDestinations.suggestions(listOf(home, office), trips, limit = 6)
        assertEquals(listOf("Rumah", "Kantor", "Bandara Soekarno-Hatta", "Supermal Karawaci"), s.map { it.place.name })
        assertEquals(CarDestinations.Source.FAVORITE, s[0].source)
        assertEquals(CarDestinations.Source.RECENT, s[2].source)
        // A recent destination points at where the trip really ended.
        assertEquals(-6.20, s[2].place.lat, 1e-9)
    }

    @Test
    fun aTripEndingAtAFavoriteIsNotListedTwice() {
        val trips = listOf(
            trip("t1", endedAt = 5_000_000L, lat = home.lat + 0.0005, lon = home.lon, end = "Jl. Imam Bonjol"), // ~55 m away
            trip("t2", endedAt = 6_000_000L, lat = -6.10, lon = 106.90, end = "rumah"), // same name, other spot
        )
        val s = CarDestinations.suggestions(listOf(home), trips, limit = 6)
        assertEquals(listOf("Rumah"), s.map { it.place.name })
    }

    @Test
    fun unnamedUnfinishedAndEmptyTripsAreSkippedAndLimitIsKept() {
        val unfinished = trip("u", endedAt = 7_000_000L, lat = -6.0, lon = 106.0, end = "Somewhere").copy(endedAt = 0L)
        val unnamed = trip("n", endedAt = 8_000_000L, lat = -6.5, lon = 106.5)
        val empty = trip("e", endedAt = 8_500_000L, lat = -6.6, lon = 106.6, end = "Kosong").copy(points = emptyList())
        val named = (1..10).map { trip("k$it", endedAt = it * 100_000L, lat = -6.0 - it * 0.05, lon = 106.0, end = "Tempat $it") }
        val s = CarDestinations.suggestions(emptyList(), listOf(unfinished, unnamed, empty) + named, limit = 4)
        assertEquals(4, s.size)
        assertEquals(listOf("Tempat 10", "Tempat 9", "Tempat 8", "Tempat 7"), s.map { it.place.name })
        assertTrue(CarDestinations.suggestions(listOf(home), emptyList(), limit = 0).isEmpty())
    }
}

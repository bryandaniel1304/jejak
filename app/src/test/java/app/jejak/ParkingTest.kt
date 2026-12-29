package app.jejak

import app.jejak.data.ActiveTrip
import app.jejak.data.Parking
import app.jejak.data.ParkingPlace
import app.jejak.data.TrackPoint
import app.jejak.data.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParkingTest {
    private val min = 60_000L
    private val hour = 60 * min
    private val t0 = 1_766_000_000_000L
    private val mall = ParkingPlace("m", "Mall", -6.2, 106.6, firstHourRp = 5_000L, nextHourRp = 4_000L)

    private fun pt(t: Long, lat: Double = -6.2, lon: Double = 106.6) = TrackPoint(lat, lon, t, speedKmh = 5.0, accuracyM = 5f)
    private fun trip(id: String, from: TrackPoint, to: TrackPoint) =
        Trip(id = id, startedAt = from.t, endedAt = to.t, points = listOf(from, to), startName = "S-$id", endName = "E-$id")

    @Test
    fun everyStartedHourIsCharged() {
        assertEquals(5_000L, Parking.fee(mall, 20 * min))
        assertEquals(5_000L, Parking.fee(mall, hour))
        assertEquals(9_000L, Parking.fee(mall, hour + 1))
        assertEquals(13_000L, Parking.fee(mall, 2 * hour + 20 * min))
        assertEquals(5_000L, Parking.fee(mall.copy(nextHourRp = 0L), 8 * hour))
    }

    @Test
    fun freeMinutesFreePlaceAndDailyCap() {
        assertEquals(0L, Parking.fee(mall.copy(freeMinutes = 10), 10 * min))
        assertEquals(5_000L, Parking.fee(mall.copy(freeMinutes = 10), 11 * min))
        assertEquals(0L, Parking.fee(mall.copy(free = true), 9 * hour))
        val capped = mall.copy(maxPerDayRp = 20_000L)
        assertEquals(20_000L, Parking.fee(capped, 9 * hour))
        assertEquals(20_000L, Parking.fee(capped, 24 * hour))
        assertEquals(24_000L, Parking.fee(capped, 25 * hour))
    }

    @Test
    fun stayIsTheGapBetweenTripsAtTheSameSpot() {
        val a = trip("a", pt(t0, -6.1), pt(t0 + 30 * min))
        val b = trip("b", pt(t0 + 150 * min), pt(t0 + 170 * min, -6.3))
        val stay = Parking.stays(listOf(b, a), null, 5).single()
        assertEquals("park-a", stay.id)
        assertEquals(2 * hour, stay.durationMs)
        assertEquals("S-b", stay.placeName)
        // Too short, or the next trip starts elsewhere: no stay.
        assertNull(Parking.stayBetween(a, pt(t0 + 33 * min), null))
        assertNull(Parking.stayBetween(a, pt(t0 + 150 * min, -6.21), null))
        // The running trip ends the newest stay.
        val active = ActiveTrip(id = "c", startedAt = t0, points = listOf(pt(t0 + 230 * min, -6.3)))
        assertEquals(listOf("park-b", "park-a"), Parking.stays(listOf(a, b), active, 5).map { it.id })
    }

    @Test
    fun tariffAppliesOnlyNearItsPlace() {
        assertEquals("m", Parking.placeAt(listOf(mall), -6.2005, 106.6005)?.id)
        assertNull(Parking.placeAt(listOf(mall), -6.203, 106.6))
    }

    @Test
    fun ledgerEntryIsAFlazzParkingSpend() {
        val a = trip("a", pt(t0, -6.1), pt(t0 + 30 * min))
        val stay = Parking.stayBetween(a, pt(t0 + 150 * min), null)!!
        val tx = Parking.flazzTx(stay, "Mall", 9_000L)
        assertEquals("SPEND", tx.kind)
        assertEquals("Parkir", tx.category)
        assertEquals("a", tx.tripId)
        val e = Parking.expense(stay, "Mall", 9_000L)
        assertEquals(tx.expenseId, e.id)
        assertTrue(e.fromFlazz)
    }

    @Test
    fun flatFeeIsChargedEvenWhenTheDriveAwayWasNotRecorded() {
        val flat = mall.copy(firstHourRp = 10_000L, nextHourRp = 0L)
        val a = trip("a", pt(t0, -6.1), pt(t0 + 30 * min))
        // Next recorded trip starts ~330 m away, the next morning.
        val next = pt(t0 + 14 * hour, -6.203)
        val stay = Parking.stayBetween(a, next, "S", places = listOf(flat))!!
        assertEquals(false, stay.exitKnown)
        assertEquals(10_000L, Parking.fee(flat, stay))
        assertEquals(a.points.last().t, Parking.flazzTx(stay, "Mall", 10_000L).timeMs)
        // By the hour nothing is charged until the user says how long it was.
        val hourly = mall.copy(firstHourRp = 5_000L, nextHourRp = 5_000L, maxPerDayRp = 15_000L)
        val unknown = Parking.stayBetween(a, next, "S", places = listOf(hourly))!!
        assertEquals(0L, Parking.fee(hourly, unknown))
        assertEquals(10_000L, Parking.fee(hourly, unknown.lasting(2)))
        assertEquals(15_000L, Parking.fee(hourly, unknown.lasting(6)))
        assertEquals("park-a", unknown.lasting(2).id)
        assertNull(Parking.stayBetween(a, next, "S", places = listOf(flat.copy(free = true))))
        assertEquals(0L, Parking.fee(mall, stay))
        // Recorded exit: still one price, however long.
        assertEquals(10_000L, Parking.fee(flat, Parking.stayBetween(a, pt(t0 + 14 * hour), "S", places = listOf(flat))!!))
    }
}

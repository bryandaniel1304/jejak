package app.jejak

import app.jejak.data.ActiveTrip
import app.jejak.data.TrackPoint
import app.jejak.data.TripRecorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripRecorderTest {

    private fun active() = ActiveTrip(id = "t1", startedAt = 1_000L)

    private fun point(lat: Double, lon: Double, t: Long, speed: Double = 0.0, accuracy: Float = 8f) =
        TrackPoint(lat = lat, lon = lon, t = t, speedKmh = speed, accuracyM = accuracy)

    @Test
    fun firstFixAnchorsTrip() {
        val result = TripRecorder.ingest(active(), point(-6.1754, 106.8272, 1_000L, speed = 0.0))
        assertEquals(1, result.points.size)
        assertEquals(0.0, result.distanceM, 0.001)
    }

    @Test
    fun poorAccuracyFirstFixDoesNotAnchorTrip() {
        val result = TripRecorder.ingest(active(), point(-6.1754, 106.8272, 1_000L, accuracy = 120f))
        assertTrue(result.points.isEmpty())
    }

    @Test
    fun secondFixAddsRealDistanceAndSpeed() {
        var trip = active()
        trip = TripRecorder.ingest(trip, point(-6.1754, 106.8272, 1_000L))
        // ~100 m north after 10 s → ~36 km/h.
        trip = TripRecorder.ingest(trip, point(-6.1745, 106.8272, 11_000L))
        assertEquals(2, trip.points.size)
        assertTrue("distance was ${trip.distanceM}", trip.distanceM in 90.0..110.0)
        assertTrue("avg was ${trip.avgSpeedKmh}", trip.avgSpeedKmh in 30.0..42.0)
        assertTrue("max was ${trip.maxSpeedKmh}", trip.maxSpeedKmh in 30.0..42.0)
    }

    @Test
    fun standingStillDoesNotAppendPoints() {
        var trip = active()
        trip = TripRecorder.ingest(trip, point(-6.1754, 106.8272, 1_000L))
        trip = TripRecorder.ingest(trip, point(-6.1754, 106.82721, 2_000L))
        assertEquals(1, trip.points.size)
        assertEquals(0.0, trip.distanceM, 0.001)
    }

    @Test
    fun noisyFixIsRejected() {
        var trip = active()
        trip = TripRecorder.ingest(trip, point(-6.1754, 106.8272, 1_000L))
        // Poor accuracy and the "movement" is smaller than its own error radius.
        trip = TripRecorder.ingest(trip, point(-6.17542, 106.82721, 2_000L, accuracy = 120f))
        assertEquals(1, trip.points.size)
    }

    @Test
    fun implausibleJumpIsRejected() {
        var trip = active()
        trip = TripRecorder.ingest(trip, point(-6.1754, 106.8272, 1_000L))
        // ~1.1 km in one second with excellent accuracy: GPS glitch, not travel.
        trip = TripRecorder.ingest(trip, point(-6.1654, 106.8272, 2_000L, accuracy = 5f))
        assertEquals(1, trip.points.size)
    }

    @Test
    fun longGapAppendsButDoesNotAddDistance() {
        var trip = active()
        trip = TripRecorder.ingest(trip, point(-6.1754, 106.8272, 1_000L))
        // 5 minutes later, 200 m away: the phone was likely asleep, do not bill the gap.
        trip = TripRecorder.ingest(trip, point(-6.1736, 106.8272, 301_000L))
        assertEquals(2, trip.points.size)
        assertEquals(0.0, trip.distanceM, 0.001)
    }

    @Test
    fun finishNeedsAtLeastOnePoint() {
        assertNull(TripRecorder.finish(active(), 5_000L))
        var trip = active()
        trip = TripRecorder.ingest(trip, point(-6.1754, 106.8272, 1_000L))
        val finished = TripRecorder.finish(trip, 61_000L, endName = "Kantor")
        assertNotNull(finished)
        assertEquals("t1", finished!!.id)
        assertEquals(60_000L, finished.durationMs)
        assertEquals("Kantor", finished.endName)
    }

    @Test
    fun betterFixPrefersNewerUnlessMuchMoreAccurate() {
        val olderAccurate = app.jejak.data.LocationFix(-6.1, 106.8, accuracyM = 5f, timeMs = 10_000L)
        val newerCoarse = app.jejak.data.LocationFix(-6.1, 106.8, accuracyM = 60f, timeMs = 20_000L)
        assertEquals(newerCoarse, TripRecorder.betterFix(olderAccurate, newerCoarse))
        val old = app.jejak.data.LocationFix(-6.1, 106.8, accuracyM = 5f, timeMs = 1_000L)
        val fresh = app.jejak.data.LocationFix(-6.1, 106.8, accuracyM = 8f, timeMs = 10_000L)
        assertEquals(fresh, TripRecorder.betterFix(old, fresh))
    }

    @Test
    fun jitterInsideAccuracyWhileStoppedAddsNoDistance() {
        var a = TripRecorder.ingest(active(), point(-6.2, 106.65, 1_000L, speed = 0.0, accuracy = 8f))
        // Stuck in traffic: fixes wander 4–7 m around the car (accuracy 8 m).
        val wobble = listOf(5.0, -4.0, 7.0, -6.0, 4.5, -7.0)
        wobble.forEachIndexed { i, m ->
            a = TripRecorder.ingest(a, point(-6.2 + m / 111_195.0, 106.65, 2_000L + i * 1_000L, accuracy = 8f))
        }
        assertEquals(0.0, a.distanceM, 0.01)
        assertEquals(1, a.points.size)
        // Moving on still counts, measured from where the car stood.
        a = TripRecorder.ingest(a, point(-6.2 + 30.0 / 111_195.0, 106.65, 10_000L, speed = 15.0, accuracy = 8f))
        assertEquals(30.0, a.distanceM, 0.5)
    }
}


package app.jejak

import app.jejak.data.RoutineDetector
import app.jejak.data.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class RoutineDetectorTest {
    private val zone = ZoneId.of("Asia/Jakarta")
    private fun at(dowDate: Int, h: Int, m: Int): Long {
        // December 2026: 7=Mon, 8=Tue ... 12=Sat, 13=Sun
        return java.time.LocalDateTime.of(2026, 12, dowDate, h, m).atZone(zone).toInstant().toEpochMilli()
    }
    private fun trip(id: String, dest: String, t: Long) =
        Trip(id = id, startedAt = t, endedAt = t + 600_000L, distanceM = 5_000.0, destinationName = dest)

    @Test
    fun detectsFrequentWeekdayRoutineAndAverageDeparture() {
        val trips = listOf(
            trip("a", "Kantor, Jakarta", at(7, 7, 10)),
            trip("b", "Kantor, Jakarta", at(8, 7, 20)),
            trip("c", "Kantor, Jakarta", at(9, 7, 15)),
            trip("d", "Mal, Tangerang", at(12, 10, 0)), // Saturday only once
            trip("e", "Sekali", at(10, 9, 0)),
        )
        val routines = RoutineDetector.detect(trips)
        assertEquals(1, routines.size)
        val r = routines.first()
        assertEquals("Kantor", r.name)
        assertEquals(3, r.visitCount)
        assertTrue(r.avgDepartMinutes in 432..438) // 07:12–07:18 avg of 07:10, 07:20, 07:15
        assertEquals("Sen–Jum", r.daysLabel)
    }

    @Test
    fun weekendRoutineAndCircularMidnightAverage() {
        val trips = listOf(
            trip("a", "SPBU", at(11, 23, 50)), // Friday 23:50
            trip("b", "SPBU", at(12, 0, 10)),  // Saturday 00:10
            trip("c", "Rumah", at(12, 14, 0)),
            trip("d", "Rumah", at(13, 15, 0)),
        )
        val routines = RoutineDetector.detect(trips, limit = 5)
        val spbu = routines.first { it.name == "SPBU" }
        // Circular mean across midnight lands at midnight (either 0 or 1440 wrapped to 0), within a few minutes.
        assertTrue("was ${spbu.avgDepartMinutes}", spbu.avgDepartMinutes <= 5 || spbu.avgDepartMinutes >= 1435)
        val rumah = routines.first { it.name == "Rumah" }
        assertEquals(2, rumah.visitCount)
        assertEquals("Sabtu–Minggu", rumah.daysLabel)
        assertEquals(14 * 60 + 30, rumah.avgDepartMinutes)
    }
}

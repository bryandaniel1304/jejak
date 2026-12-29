package app.jejak

import app.jejak.data.DeparturePlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class DeparturePlannerTest {
    private val zone = ZoneId.of("Asia/Jakarta")
    private fun ms(y: Int, mo: Int, d: Int, h: Int, m: Int): Long =
        LocalDateTime.of(y, mo, d, h, m).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun plansDepartureFromArrivalMinusRouteDurationAndBuffer() {
        val now = ms(2026, 12, 18, 7, 0)
        val plan = DeparturePlanner.plan(now, 8, 0, travelDurationS = 1800.0, bufferMin = 10)
        assertNotNull(plan)
        assertEquals(ms(2026, 12, 18, 8, 0), plan!!.arriveAtMs)
        assertEquals(ms(2026, 12, 18, 7, 20), plan.departAtMs) // 08:00 − 30 mnt − 10 mnt buffer
        assertFalse(plan.nextDay)
    }

    @Test
    fun passedArrivalTimeTargetsTomorrow() {
        val now = ms(2026, 12, 18, 7, 0)
        val plan = DeparturePlanner.plan(now, 6, 30, travelDurationS = 1800.0, bufferMin = 0)!!
        assertEquals(ms(2026, 12, 19, 6, 30), plan.arriveAtMs)
        assertEquals(ms(2026, 12, 19, 6, 0), plan.departAtMs)
        assertTrue(plan.nextDay)
    }

    @Test
    fun rejectsPlanWhoseDepartureAlreadyPassedOrInvalidClock() {
        val now = ms(2026, 12, 18, 7, 50)
        // Arrive 08:00 with 30-minute trip → would need to leave 07:30, already past.
        assertNull(DeparturePlanner.plan(now, 8, 0, travelDurationS = 1800.0, bufferMin = 0))
        assertNull(DeparturePlanner.plan(now, 25, 0, travelDurationS = 600.0, bufferMin = 0))
        assertNull(DeparturePlanner.plan(now, 12, 61, travelDurationS = 600.0, bufferMin = 0))
    }
}

package app.jejak.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class DeparturePlan(
    val arriveAtMs: Long,
    val departAtMs: Long,
    val travelS: Double,
    val bufferMin: Int,
    val nextDay: Boolean,
)

object DeparturePlanner {
    private val zone: ZoneId = ZoneId.of("Asia/Jakarta")

    /**
     * Plans when to leave for a desired arrival clock time (WIB).
     * If the arrival time already passed today it targets tomorrow.
     * Departure = arrival − Google Routes duration − user buffer.
     */
    fun plan(
        nowMs: Long,
        arriveHour: Int,
        arriveMinute: Int,
        travelDurationS: Double,
        bufferMin: Int,
    ): DeparturePlan? {
        if (arriveHour !in 0..23 || arriveMinute !in 0..59) return null
        val zdt = Instant.ofEpochMilli(nowMs).atZone(zone)
        var arriveDate: LocalDate = zdt.toLocalDate()
        var arrive = arriveDate.atTime(LocalTime.of(arriveHour, arriveMinute)).atZone(zone).toInstant().toEpochMilli()
        var nextDay = false
        if (arrive <= nowMs) {
            arriveDate = arriveDate.plusDays(1)
            arrive = arriveDate.atTime(LocalTime.of(arriveHour, arriveMinute)).atZone(zone).toInstant().toEpochMilli()
            nextDay = true
        }
        val safeBuffer = bufferMin.coerceIn(0, 60)
        val depart = arrive - (travelDurationS.coerceAtLeast(0.0) * 1000.0).toLong() - safeBuffer * 60_000L
        if (depart <= nowMs) return null
        return DeparturePlan(arriveAtMs = arrive, departAtMs = depart, travelS = travelDurationS, bufferMin = safeBuffer, nextDay = nextDay)
    }
}

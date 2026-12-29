package app.jejak.data

import java.time.Instant
import java.time.ZoneId
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class Routine(
    val name: String,
    val visitCount: Int,
    /** Average departure time as minutes after midnight (WIB), circular mean. */
    val avgDepartMinutes: Int,
    val weekdayVisits: Int,
    val weekendVisits: Int,
    val lastVisitMs: Long,
) {
    val departLabel: String get() = String.format(java.util.Locale.US, "%02d:%02d", avgDepartMinutes / 60, avgDepartMinutes % 60)

    /** "Sen–Jum" when mostly weekdays, "Sabtu–Minggu" when mostly weekends, else "campuran". */
    val daysLabel: String
        get() = when {
            visitCount <= 0 -> ""
            weekdayVisits >= visitCount * 0.8 -> "Sen–Jum"
            weekendVisits >= visitCount * 0.8 -> "Sabtu–Minggu"
            else -> "campuran"
        }
}

/**
 * Learns recurring trips from real recorded journeys: how often the user ends up at
 * a place and the usual departure time (WIB). No fake schedules.
 */
object RoutineDetector {
    private val zone: ZoneId = ZoneId.of("Asia/Jakarta")

    fun detect(trips: List<Trip>, now: Long = System.currentTimeMillis(), minVisits: Int = 2, limit: Int = 3): List<Routine> {
        data class Entry(val name: String, val trip: Trip)

        val entries = trips.mapNotNull { trip ->
            val raw = trip.destinationName ?: trip.endName ?: return@mapNotNull null
            val name = raw.substringBefore(",").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Entry(name, trip)
        }.filter { it.trip.distanceM > 50.0 }

        val grouped = entries.groupBy { it.name.lowercase() }
        return grouped.values.mapNotNull { list ->
            if (list.size < minVisits) return@mapNotNull null
            val label = list.groupingBy { it.name }.eachCount().maxByOrNull { it.value }?.key ?: list.first().name
            val times = list.map { it.trip.startedAt }
            // Circular mean so routines around midnight (23:59 & 00:01) average correctly.
            var sumSin = 0.0
            var sumCos = 0.0
            var weekdays = 0
            var weekends = 0
            times.forEach { t ->
                val zdt = Instant.ofEpochMilli(t).atZone(zone)
                val minutes = zdt.hour * 60 + zdt.minute
                val angle = 2.0 * Math.PI * minutes / 1440.0
                sumSin += sin(angle)
                sumCos += cos(angle)
                if (zdt.dayOfWeek.value <= 5) weekdays++ else weekends++
            }
            var avg = (atan2(sumSin, sumCos) / (2.0 * Math.PI) * 1440.0).roundToInt()
            if (avg < 0) avg += 1440
            if (avg >= 1440) avg -= 1440
            Routine(
                name = label,
                visitCount = list.size,
                avgDepartMinutes = avg,
                weekdayVisits = weekdays,
                weekendVisits = weekends,
                lastVisitMs = times.maxOrNull() ?: 0L,
            )
        }.sortedWith(compareByDescending<Routine> { it.visitCount }.thenByDescending { it.lastVisitMs })
            .take(limit)
    }
}

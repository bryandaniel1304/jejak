package app.jejak.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** WGS84 point. */
data class LatLon(val lat: Double, val lon: Double)

/** Great-circle distance in metres. */
fun haversineM(from: LatLon, to: LatLon): Double {
    val r = 6_371_008.8
    val dLat = Math.toRadians(to.lat - from.lat)
    val dLon = Math.toRadians(to.lon - from.lon)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(from.lat)) * cos(Math.toRadians(to.lat)) *
        sin(dLon / 2) * sin(dLon / 2)
    return 2 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

/** Initial bearing from [from] to [to] in degrees, clockwise from true north. */
fun bearingDegrees(from: LatLon, to: LatLon): Double {
    val phi1 = Math.toRadians(from.lat)
    val phi2 = Math.toRadians(to.lat)
    val dLon = Math.toRadians(to.lon - from.lon)
    val y = sin(dLon) * cos(phi2)
    val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
    return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
}

/** "Rp 35.000" — Indonesian thousands separator, no decimals. */
fun formatRp(amount: Long): String {
    val negative = amount < 0
    val digits = kotlin.math.abs(amount).toString()
    val out = StringBuilder()
    digits.forEachIndexed { i, c ->
        if (i > 0 && (digits.length - i) % 3 == 0) out.append('.')
        out.append(c)
    }
    return (if (negative) "-Rp " else "Rp ") + out.toString()
}

/** Compact rupiah for tiles: "Rp 1,2 jt" / "Rp 35 rb" when very large. */
fun formatRpCompact(amount: Long): String = when {
    kotlin.math.abs(amount) >= 1_000_000 -> {
        val millions = amount / 1_000_000.0
        "Rp " + String.format(Locale.US, "%.1f", millions).replace('.', ',') + " jt"
    }
    else -> formatRp(amount)
}

/** "850 m" / "3,4 km" / "123 km" — accurate to what GPS can actually tell. */
fun formatDistance(meters: Double): String = when {
    meters < 1000.0 -> "${meters.roundToInt()} m"
    meters < 100_000.0 -> String.format(Locale.US, "%.1f", meters / 1000.0).replace('.', ',') + " km"
    else -> "${(meters / 1000.0).roundToInt()} km"
}

/** "00:05:12" clock style for a trip duration. */
fun formatClock(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
}

/** "1 j 12 mnt" / "48 mnt" / "35 dtk" — readable duration. */
fun formatDuration(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(0L)
    return when {
        totalMin < 1 -> "${(ms / 1000L).coerceAtLeast(0L)} dtk"
        totalMin < 60 -> "$totalMin mnt"
        else -> "${totalMin / 60} j ${totalMin % 60} mnt"
    }
}

/** "24 km/j" / "7 km/j" — speed rounded to whole km/h. */
fun formatSpeed(kmh: Double): String = "${kmh.roundToInt().coerceAtLeast(0)} km/j"

fun formatCoords(lat: Double, lon: Double): String =
    String.format(Locale.US, "%.4f, %.4f", lat, lon)

private val jakarta: ZoneId = ZoneId.of("Asia/Jakarta")
private val dayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale("id", "ID"))
private val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale("id", "ID"))
private val fullFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", Locale("id", "ID"))

fun formatDate(ms: Long): String = dayFmt.format(Instant.ofEpochMilli(ms).atZone(jakarta))
fun formatTime(ms: Long): String = timeFmt.format(Instant.ofEpochMilli(ms).atZone(jakarta))
fun formatDateTime(ms: Long): String = fullFmt.format(Instant.ofEpochMilli(ms).atZone(jakarta))

/** "Hari ini" / "Kemarin" / "17 Des". */
fun formatDayLabel(ms: Long, now: Long = System.currentTimeMillis()): String {
    val zone = jakarta
    val d = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when (d) {
        today -> "Hari ini"
        today.minusDays(1) -> "Kemarin"
        else -> dayFmt.format(d)
    }
}

fun startOfTodayMs(now: Long = System.currentTimeMillis()): Long {
    val zone = jakarta
    val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return today.atStartOfDay(zone).toInstant().toEpochMilli()
}

fun startOfMonthMs(now: Long = System.currentTimeMillis()): Long {
    val zone = jakarta
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
}

/** Age label for "diperbarui" style captions. */
fun formatAge(timeMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val sec = ((nowMs - timeMs) / 1000L).coerceAtLeast(0L)
    return when {
        sec < 5 -> "baru saja"
        sec < 60 -> "$sec dtk lalu"
        sec < 3600 -> "${sec / 60} mnt lalu"
        sec < 86_400 -> "${sec / 3600} jam lalu"
        else -> "${sec / 86_400} hari lalu"
    }
}

/** Compass label 8 arah untuk arah perjalanan. */
fun compassDirection(bearing: Double): String {
    val names = listOf("utara", "timur laut", "timur", "tenggara", "selatan", "barat daya", "barat", "barat laut")
    val normalized = ((bearing % 360.0) + 360.0) % 360.0
    return names[(((normalized + 22.5) / 45.0).toInt()) % 8]
}

/** "30,5 L" or "30 L" for real fill volumes. */
fun formatLiters(liters: Double): String {
    val rounded = Math.round(liters * 10.0) / 10.0
    return if (kotlin.math.abs(rounded - Math.round(rounded)) < 0.01) "${Math.round(rounded)} L" else String.format(java.util.Locale("id", "ID"), "%.1f L", rounded)
}

/** "12,5 km/L" for fuel consumption estimates. */
fun formatKmPerLiter(value: Double): String = String.format(java.util.Locale("id", "ID"), "%.1f km/L", value)

fun formatKwh(kwh: Double): String {
    val rounded = Math.round(kwh * 10.0) / 10.0
    return if (kotlin.math.abs(rounded - Math.round(rounded)) < 0.01) "${Math.round(rounded)} kWh" else String.format(java.util.Locale("id", "ID"), "%.1f kWh", rounded)
}

fun formatKmPerKwh(value: Double): String = String.format(java.util.Locale("id", "ID"), "%.1f km/kWh", value)

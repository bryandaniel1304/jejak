package app.jejak.data

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

/** How a plaza takes money: open roads charge a flat tariff, closed roads pair an entry with an exit. */
enum class PlazaRole { PAY, ENTRY, EXIT, BOTH }

/** One toll plaza (a group of booths facing one direction) with the lane heading at the booths. */
data class TollPlaza(
    val id: Long,
    val name: String,
    val ruasId: String,
    /** Gate code in the BPJT tariff table, only for closed-system roads. */
    val code: String?,
    val role: PlazaRole,
    val lat: Double,
    val lon: Double,
    val headingDeg: Int,
    val radiusM: Int,
) {
    val point: LatLon get() = LatLon(lat, lon)
    val label: String get() = if (name.isBlank()) "" else "GT $name"
}

/**
 * One toll road with its Golongan I tariff from the official BPJT table
 * (bpjt.pu.go.id "Info Tarif dan Golongan", 2026). Open roads have one flat tariff; closed roads
 * list a tariff per entry–exit pair (valid both ways).
 */
data class TollRuas(
    val id: String,
    val name: String,
    val flatRp: Long = 0L,
    val fares: Map<Pair<String, String>, Long> = emptyMap(),
) {
    val isClosed: Boolean get() = fares.isNotEmpty()

    fun fare(from: String, to: String): Long? = fares[from to to] ?: fares[to to from]

    /** Tariff charged when the entry record is missing: the longest trip ending at [code]. */
    fun maxFareAt(code: String): Long =
        fares.filterKeys { it.first == code || it.second == code }.values.maxOrNull() ?: 0L
}

object TollNetwork {

    val ruas: Map<String, TollRuas> = listOf(
        TollRuas("jt", "Tol Jakarta–Tangerang", flatRp = 8_500),
        TollRuas("jorr", "Tol JORR", flatRp = 17_000),
        TollRuas("jorr-w1", "Tol JORR W1", flatRp = 17_000),
        TollRuas("sedyatmo", "Tol Sedyatmo", flatRp = 8_500),
        TollRuas("kataraja", "Tol Kamal–Teluknaga–Rajeg", flatRp = 11_000),
        TollRuas("ctc", "Tol Dalam Kota", flatRp = 11_000),
        TollRuas("harbour", "Tol Pelabuhan", flatRp = 11_000),
        TollRuas("priok", "Tol Akses Tanjung Priok", flatRp = 17_000),
        TollRuas(
            "cbk",
            "Tol Cengkareng–Kunciran",
            fares = mapOf(
                ("JC Benda" to "Tanah Tinggi") to 15_500L,
                ("JC Benda" to "Pinang") to 23_500L,
                ("JC Benda" to "JC Kunciran") to 27_000L,
                ("Benda Utama" to "Tanah Tinggi") to 10_500L,
                ("Benda Utama" to "Pinang") to 19_000L,
                ("Benda Utama" to "JC Kunciran") to 22_500L,
                ("Buaran Indah" to "Pinang") to 5_000L,
                ("Buaran Indah" to "JC Kunciran") to 9_000L,
                ("Pinang" to "JC Kunciran") to 3_000L,
            ),
        ),
        TollRuas(
            "ks",
            "Tol Kunciran–Serpong",
            fares = mapOf(
                ("JC Kunciran" to "SS Parigi") to 13_000L,
                ("JC Kunciran" to "JC Serpong") to 21_500L,
                ("SS Parigi" to "JC Serpong") to 8_500L,
            ),
        ),
    ).associateBy { it.id }

    val plazas: List<TollPlaza> get() = TOLL_PLAZAS

    private const val CELL_DEG = 0.01

    private val grid: Map<Long, List<TollPlaza>> by lazy {
        TOLL_PLAZAS.groupBy { cellKey(it.lat, it.lon) }
    }

    private fun cellKey(lat: Double, lon: Double): Long {
        val x = floor(lon / CELL_DEG).toLong()
        val y = floor(lat / CELL_DEG).toLong()
        return (y shl 32) xor (x and 0xffffffffL)
    }

    /** Plazas whose radius contains the point (cheap grid lookup, no allocation when none is near). */
    fun plazasAt(lat: Double, lon: Double): List<TollPlaza> {
        var out: MutableList<TollPlaza>? = null
        val cx = floor(lon / CELL_DEG).toLong()
        val cy = floor(lat / CELL_DEG).toLong()
        for (dy in -1L..1L) for (dx in -1L..1L) {
            val key = ((cy + dy) shl 32) xor ((cx + dx) and 0xffffffffL)
            val cell = grid[key] ?: continue
            for (p in cell) {
                if (distanceM(lat, lon, p.lat, p.lon) <= p.radiusM) {
                    if (out == null) out = mutableListOf()
                    out.add(p)
                }
            }
        }
        return out ?: emptyList()
    }

    /** Plazas within [radiusM] of the point plus each plaza's own radius (used for route pricing). */
    fun plazasNear(lat: Double, lon: Double, extraM: Double): List<TollPlaza> {
        val out = mutableListOf<TollPlaza>()
        val cx = floor(lon / CELL_DEG).toLong()
        val cy = floor(lat / CELL_DEG).toLong()
        for (dy in -1L..1L) for (dx in -1L..1L) {
            val key = ((cy + dy) shl 32) xor ((cx + dx) and 0xffffffffL)
            grid[key]?.forEach { p -> if (distanceM(lat, lon, p.lat, p.lon) <= p.radiusM + extraM) out.add(p) }
        }
        return out
    }

    // Equirectangular distance: exact enough within a plaza radius and much cheaper than haversine.
    internal fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val kx = 111_320.0 * cos(Math.toRadians((lat1 + lat2) / 2.0))
        return hypot((lon2 - lon1) * kx, (lat2 - lat1) * 110_574.0)
    }

    internal fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val x = (lon2 - lon1) * cos(Math.toRadians(lat1))
        val y = lat2 - lat1
        return (Math.toDegrees(atan2(x, y)) + 360.0) % 360.0
    }

    internal fun headingDiff(a: Double, b: Double): Double = abs(((a - b + 540.0) % 360.0) - 180.0)
}

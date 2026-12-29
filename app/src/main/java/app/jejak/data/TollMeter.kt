package app.jejak.data

/** One passage through a toll plaza: the car stopped at its booths, or a planned route crosses it. */
data class TollTap(val plaza: TollPlaza, val timeMs: Long)

/** What a tap costs. Zero-rupiah taps (closed-road entries, roads already paid) are kept for context. */
data class TollCharge(
    val id: String,
    val tripId: String,
    val timeMs: Long,
    val plaza: TollPlaza,
    val ruas: TollRuas,
    val amountRp: Long,
    val kind: Kind,
    /** Entry gate code for a closed-road exit. */
    val fromCode: String? = null,
) {
    enum class Kind { PAY, ENTRY, ALREADY_PAID, EXIT, EXIT_WITHOUT_ENTRY }

    /** e.g. "Tol Jakarta–Tangerang · GT Karawaci". */
    val label: String get() = listOf(ruas.name, plaza.label).filter { it.isNotBlank() }.joinToString(" · ")
}

/**
 * Turns gate taps into tariffs: an open road charges its flat Gol I tariff once per visit, a
 * closed road remembers the entry gate and charges the BPJT entry–exit fare at the exit. An exit
 * whose entry was not seen charges the longest fare ending there, as the card reader would.
 */
class TollFareBook(
    private val openVisitGapMs: Long = OPEN_VISIT_GAP_MS,
    private val closedMaxMs: Long = CLOSED_MAX_MS,
) {
    private val lastOpenTap = HashMap<String, Long>()
    private val entries = HashMap<String, Pair<String, Long>>()

    fun charge(tripId: String, tap: TollTap): TollCharge? {
        val plaza = tap.plaza
        val ruas = TollNetwork.ruas[plaza.ruasId] ?: return null
        val t = tap.timeMs
        fun make(amount: Long, kind: TollCharge.Kind, from: String? = null) = TollCharge(
            id = "toll-${tripId.take(8)}-${plaza.id}-${t / 1000L}",
            tripId = tripId,
            timeMs = t,
            plaza = plaza,
            ruas = ruas,
            amountRp = amount,
            kind = kind,
            fromCode = from,
        )
        if (!ruas.isClosed) {
            val previous = lastOpenTap[ruas.id]
            // Sliding window: a long jam on the same road is still one visit.
            lastOpenTap[ruas.id] = t
            return if (previous != null && t - previous < openVisitGapMs) {
                make(0L, TollCharge.Kind.ALREADY_PAID)
            } else {
                make(ruas.flatRp, TollCharge.Kind.PAY)
            }
        }
        val code = plaza.code ?: return null
        val entry = entries[ruas.id]
        if (entry != null && entry.first == code && plaza.role != PlazaRole.EXIT) {
            entries[ruas.id] = code to t
            return make(0L, TollCharge.Kind.ENTRY)
        }
        val isEntry = plaza.role == PlazaRole.ENTRY || (plaza.role == PlazaRole.BOTH && entry == null)
        if (isEntry) {
            entries[ruas.id] = code to t
            return make(0L, TollCharge.Kind.ENTRY)
        }
        entries.remove(ruas.id)
        if (entry != null && t - entry.second < closedMaxMs && entry.first != code) {
            val fare = ruas.fare(entry.first, code) ?: ruas.maxFareAt(code)
            return make(fare, TollCharge.Kind.EXIT, entry.first)
        }
        return make(ruas.maxFareAt(code), TollCharge.Kind.EXIT_WITHOUT_ENTRY)
    }

    companion object {
        const val OPEN_VISIT_GAP_MS = 40L * 60_000L
        const val CLOSED_MAX_MS = 4L * 3_600_000L
    }
}

/**
 * Detects Flazz taps on a recorded GPS track. A tap is a drive through a plaza in its lane
 * direction with a stop at its booths. The booths of a wide or tandem plaza lie well before or
 * after the mapped point, so the stop may be up to [STOP_REACH_M] of driving away from it.
 * Feeding is incremental and deterministic: a passage is judged only once the car has driven on
 * (or [CONTEXT_MS] passed), so replaying the same points after a restart yields the same charges
 * with the same ids.
 */
class TollMeter(val tripId: String) {

    private var cursor = 0
    private val lastAtPlaza = HashMap<Long, Long>()
    private val fares = TollFareBook()

    /** Processes fixes not judged yet; returns the charges they produced (zero-rupiah ones too). */
    fun feed(points: List<TrackPoint>, final: Boolean = false): List<TollCharge> {
        if (cursor > points.size) cursor = points.size
        var out: MutableList<TollCharge>? = null
        while (cursor < points.size) {
            val k = cursor
            val q = points[k]
            val near = TollNetwork.plazasAt(q.lat, q.lon)
            if (near.isNotEmpty() && !final && !hasForwardContext(points, k)) break
            val stop = if (near.isNotEmpty()) nearestStop(points, k) else null
            for (plaza in near) {
                val last = lastAtPlaza[plaza.id]
                if (last != null && q.t - last < DEDUPE_MS) {
                    lastAtPlaza[plaza.id] = q.t
                    continue
                }
                if (stop == null) continue
                val heading = headingAt(points, k)
                if (heading != null && TollNetwork.headingDiff(heading, plaza.headingDeg.toDouble()) > HEADING_TOLERANCE_DEG) continue
                lastAtPlaza[plaza.id] = q.t
                fares.charge(tripId, TollTap(plaza, stop.t))?.let {
                    if (out == null) out = mutableListOf()
                    out!!.add(it)
                }
            }
            cursor++
        }
        return out ?: emptyList()
    }

    private fun isSlowAndAccurate(q: TrackPoint): Boolean =
        q.speedKmh <= STOP_SPEED_KMH && q.accuracyM <= MAX_ACCURACY_M

    /** The slow fix closest to fix k along the driven path, within [STOP_REACH_M] and [CONTEXT_MS]. */
    private fun nearestStop(points: List<TrackPoint>, k: Int): TrackPoint? {
        val q = points[k]
        if (isSlowAndAccurate(q)) return q
        var best: TrackPoint? = null
        var bestM = STOP_REACH_M
        for (step in intArrayOf(-1, 1)) {
            var driven = 0.0
            var i = k + step
            while (i in points.indices) {
                val p = points[i]
                val prev = points[i - step]
                driven += TollNetwork.distanceM(prev.lat, prev.lon, p.lat, p.lon)
                if (driven > bestM || kotlin.math.abs(p.t - q.t) > CONTEXT_MS) break
                if (isSlowAndAccurate(p)) {
                    best = p
                    bestM = driven
                    break
                }
                i += step
            }
        }
        return best
    }

    private fun hasForwardContext(points: List<TrackPoint>, k: Int): Boolean {
        val q = points[k]
        var driven = 0.0
        for (i in k + 1 until points.size) {
            val p = points[i]
            driven += TollNetwork.distanceM(points[i - 1].lat, points[i - 1].lon, p.lat, p.lon)
            if (p.t - q.t > CONTEXT_MS || driven > STOP_REACH_M) return true
            // Already stopped here: only the driving direction is still needed.
            if (isSlowAndAccurate(q) && TollNetwork.distanceM(q.lat, q.lon, p.lat, p.lon) >= HEADING_SPAN_M) return true
        }
        return false
    }

    /** Travel direction through fix k from the nearest fixes ≥ 20 m before and after it. */
    private fun headingAt(points: List<TrackPoint>, k: Int): Double? {
        val q = points[k]
        var before: TrackPoint? = null
        for (i in k - 1 downTo 0) {
            val p = points[i]
            if (q.t - p.t > HEADING_WINDOW_MS) break
            if (TollNetwork.distanceM(q.lat, q.lon, p.lat, p.lon) >= HEADING_SPAN_M) { before = p; break }
        }
        var after: TrackPoint? = null
        for (i in k + 1 until points.size) {
            val p = points[i]
            if (p.t - q.t > HEADING_WINDOW_MS) break
            if (TollNetwork.distanceM(q.lat, q.lon, p.lat, p.lon) >= HEADING_SPAN_M) { after = p; break }
        }
        return when {
            before != null && after != null -> TollNetwork.bearingDeg(before.lat, before.lon, after.lat, after.lon)
            before != null -> TollNetwork.bearingDeg(before.lat, before.lon, q.lat, q.lon)
            after != null -> TollNetwork.bearingDeg(q.lat, q.lon, after.lat, after.lon)
            else -> null
        }
    }

    companion object {
        const val STOP_SPEED_KMH = 15.0
        const val MAX_ACCURACY_M = 35f
        const val HEADING_TOLERANCE_DEG = 45.0
        const val HEADING_SPAN_M = 20.0
        const val HEADING_WINDOW_MS = 90_000L
        /** Booths of a wide plaza stand up to this far (driven) from its mapped point. */
        const val STOP_REACH_M = 130.0
        const val CONTEXT_MS = 120_000L
        const val DEDUPE_MS = 5L * 60_000L

        /** All charges of a finished track, e.g. to recompute an old trip. */
        fun replay(tripId: String, points: List<TrackPoint>): List<TollCharge> =
            TollMeter(tripId).feed(points, final = true)
    }
}

/** Prices a planned route by simulating the gates its polyline drives through. */
object TollRoutePricer {

    private const val MIN_VERTEX_SPACING_M = 8.0
    private const val ROUTE_TOLERANCE_M = 12.0

    /** Gate passages along [points], as (distance along the route in m, charge). */
    fun price(points: List<LatLon>): List<Pair<Double, TollCharge>> {
        if (points.size < 2) return emptyList()
        val poly = ArrayList<LatLon>(points.size)
        poly += points.first()
        for (i in 1 until points.size) {
            val p = points[i]
            val last = poly.last()
            if (TollNetwork.distanceM(last.lat, last.lon, p.lat, p.lon) >= MIN_VERTEX_SPACING_M || i == points.lastIndex) poly += p
        }
        if (poly.size < 2) return emptyList()
        val cum = DoubleArray(poly.size)
        for (i in 1 until poly.size) {
            cum[i] = cum[i - 1] + TollNetwork.distanceM(poly[i - 1].lat, poly[i - 1].lon, poly[i].lat, poly[i].lon)
        }
        var minLat = Double.MAX_VALUE; var maxLat = -Double.MAX_VALUE
        var minLon = Double.MAX_VALUE; var maxLon = -Double.MAX_VALUE
        for (p in poly) {
            if (p.lat < minLat) minLat = p.lat
            if (p.lat > maxLat) maxLat = p.lat
            if (p.lon < minLon) minLon = p.lon
            if (p.lon > maxLon) maxLon = p.lon
        }
        val taps = mutableListOf<Pair<Double, TollPlaza>>()
        for (plaza in TollNetwork.plazas) {
            if (plaza.lat < minLat - 0.002 || plaza.lat > maxLat + 0.002 || plaza.lon < minLon - 0.002 || plaza.lon > maxLon + 0.002) continue
            // The route must run through the booths, not past a ramp gate beside the main carriageway.
            val tolerance = (plaza.radiusM - 30).coerceAtLeast(0) + ROUTE_TOLERANCE_M
            for (i in 0 until poly.size - 1) {
                val a = poly[i]
                val b = poly[i + 1]
                if (kotlin.math.abs(a.lat - plaza.lat) > 0.01 || kotlin.math.abs(a.lon - plaza.lon) > 0.01) continue
                val (d, t) = project(plaza.lat, plaza.lon, a, b)
                if (d > tolerance) continue
                val bearing = TollNetwork.bearingDeg(a.lat, a.lon, b.lat, b.lon)
                if (TollNetwork.headingDiff(bearing, plaza.headingDeg.toDouble()) > TollMeter.HEADING_TOLERANCE_DEG) continue
                taps += (cum[i] + t * (cum[i + 1] - cum[i])) to plaza
                break
            }
        }
        taps.sortBy { it.first }
        // One journey: an open road is paid once and a closed road's entry never expires.
        val book = TollFareBook(openVisitGapMs = Long.MAX_VALUE, closedMaxMs = Long.MAX_VALUE)
        return taps.mapNotNull { (along, plaza) ->
            book.charge("route", TollTap(plaza, along.toLong()))?.let { along to it }
        }
    }

    /** Distance in m from the point to segment a–b, and the projection's position along it (0..1). */
    private fun project(lat: Double, lon: Double, a: LatLon, b: LatLon): Pair<Double, Double> {
        val kx = 111_320.0 * kotlin.math.cos(Math.toRadians(lat))
        val ky = 110_574.0
        val ax = (a.lon - lon) * kx
        val ay = (a.lat - lat) * ky
        val dx = (b.lon - a.lon) * kx
        val dy = (b.lat - a.lat) * ky
        val len2 = dx * dx + dy * dy
        val t = if (len2 < 1e-9) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
        return kotlin.math.hypot(ax + t * dx, ay + t * dy) to t
    }
}

/** How a gate charge is written to the Flazz ledger and the expense list (ids are deterministic). */
object TollLedger {
    const val CATEGORY = "Tol"

    fun expenseId(charge: TollCharge): String = "exp-${charge.id}"

    fun flazzTx(charge: TollCharge): FlazzTx = FlazzTx(
        id = charge.id,
        timeMs = charge.timeMs,
        kind = KIND_SPEND,
        amountRp = charge.amountRp,
        category = CATEGORY,
        note = charge.label,
        tripId = charge.tripId.takeIf { it.isNotBlank() },
        expenseId = expenseId(charge),
    )

    // Same note shape as a manual Flazz spend ("Flazz · <category> — <note>").
    fun expense(charge: TollCharge): Expense = Expense(
        id = expenseId(charge),
        timeMs = charge.timeMs,
        amountRp = charge.amountRp,
        category = "Flazz",
        note = "Flazz · $CATEGORY — ${charge.label}",
        tripId = charge.tripId.takeIf { it.isNotBlank() },
        fromFlazz = true,
    )
}

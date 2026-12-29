package app.jejak.data

import kotlin.math.roundToLong

/** Where a toll section's rupiah figure came from. */
/** GATE: official BPJT Gol I tariff of a known plaza the route drives through. */
enum class TollRateSource { GATE, GOOGLE, CATALOG, PROFILE, ESTIMATE }

/** One toll-road section on the active route (e.g. Jl. Tol Becakayu, 10,5 km, Rp 23.000). */
data class TollSegment(
    val id: String,
    val roadName: String,
    val startDistanceM: Double,
    val endDistanceM: Double,
    val distanceM: Double,
    val rateRp: Long,
    val source: TollRateSource,
    /** Where the price pill is drawn on the map. */
    val midPoint: LatLon,
    /** Route distance at which the exit gate (Flazz tap) is considered crossed. */
    val triggerDistanceM: Double,
    /** Paying gate, e.g. "GT Karawaci", when the price comes from the plaza catalog. */
    val gateName: String? = null,
) {
    val isEstimate: Boolean get() = source == TollRateSource.PROFILE || source == TollRateSource.ESTIMATE

    /** Stable key for deduplicating charges across reroutes on the same trip (~550 m grid). */
    val paymentKey: String
        get() = "${TollCatalog.slug(roadName)}:${(midPoint.lat * 200.0).roundToLong()}:${(midPoint.lon * 200.0).roundToLong()}"

    val shortLabel: String get() = if (isEstimate) "Tol ± ${formatRp(rateRp)}" else "Tol ${formatRp(rateRp)}"
}

/** All toll sections detected on a route, with their local Gol I tariff. */
data class TollRoute(
    val segments: List<TollSegment> = emptyList(),
) {
    val usesToll: Boolean get() = segments.isNotEmpty()
    val totalRp: Long get() = segments.sumOf { it.rateRp }
    val hasEstimate: Boolean get() = segments.any { it.isEstimate }

    fun remainingSegments(traveledM: Double, paidKeys: Set<String> = emptySet()): List<TollSegment> =
        segments.filter { it.paymentKey !in paidKeys && traveledM < it.triggerDistanceM }

    fun remainingTotalRp(traveledM: Double, paidKeys: Set<String> = emptySet()): Long =
        remainingSegments(traveledM, paidKeys).sumOf { it.rateRp }
}

/** A toll payment that was automatically deducted from the Flazz ledger at a gate. */
data class TollEvent(
    val id: String,
    val roadName: String,
    val amountRp: Long,
    /** The card that paid and its balance after this tap. */
    val cardText: String,
    val timeMs: Long,
    val tripId: String? = null,
    /** Plaza that was tapped, when the deduction came from the gate meter. */
    val plazaId: Long? = null,
)

/**
 * Pure toll logic: reads Google Routes steps, finds contiguous toll-road sections, gives each
 * a local tariff, and tells navigation when a section's exit gate has been crossed.
 */
object TollEngine {

    const val TOLL_TRIGGER_BEFORE_END_M = 60.0
    const val DEFAULT_FALLBACK_RATE_PER_KM_RP = 1_000L

    private val tollRegex = Regex("(?i)(jalan tol|gerbang tol|\\btol\\b|\\btoll\\b|jorr|turnpike)")

    private val explicitTollNameRegex =
        Regex("(?i)\\b(?:jl\\.?|jalan)\\s+tol\\s+([^|,;\\n]+)")

    fun isTollText(text: String): Boolean = text.isNotBlank() && tollRegex.containsMatchIn(text)

    /**
     * Extracts a human road name from one step. Returns null for generic "Jalan tol" steps so
     * the caller can carry the previous/route-description name forward.
     */
    fun extractRoadName(text: String): String? {
        val flat = text.replace('\n', '|')
        val match = explicitTollNameRegex.find(flat)
        if (match != null) {
            var name = match.groupValues[1]
                .split('|')
                .first()
                .replace(Regex("(?i)\\b(?:jalan tol|gerbang tol|menuju|masuk|keluar|ambil)\\b.*$"), "")
                .trim()
                .trim('.', ',', '-', '–', ':', ' ')
            if (name.isNotBlank()) return name
        }
        return TollCatalog.match(listOf(flat))?.displayName
    }

    /**
     * Toll sections of a route. Gates of the Jabodetabek plaza catalog are simulated along the
     * polyline, so the price shown is exactly what the gate meter deducts later; toll roads the
     * catalog does not cover keep the step-based estimate.
     */
    fun analyze(route: RouteInfo?, ratePerKmRp: Long = 0L): TollRoute {
        if (route == null) return TollRoute()
        val points = route.points
        if (points.size < 2 || route.distanceM <= 0.0) return TollRoute()
        val steps = analyzeSteps(route, ratePerKmRp)
        val taps = TollRoutePricer.price(points)
        if (taps.none { it.second.amountRp > 0L }) return steps
        val scale = polylineLength(points).let { if (it > 1.0) route.distanceM / it else 1.0 }
        val tapDistances = taps.map { it.first * scale }
        val gates = taps.filter { it.second.amountRp > 0L }.map { (along, charge) ->
            val atM = (along * scale).coerceIn(0.0, route.distanceM)
            val entryM = if (charge.fromCode != null) {
                taps.lastOrNull { it.second.ruas.id == charge.ruas.id && it.second.kind == TollCharge.Kind.ENTRY && it.first <= along }
                    ?.first?.times(scale)
            } else null
            val startM = (entryM ?: atM).coerceAtMost(atM)
            TollSegment(
                id = "gate-${charge.plaza.id}",
                roadName = charge.ruas.name,
                startDistanceM = startM,
                endDistanceM = atM,
                distanceM = atM - startM,
                rateRp = charge.amountRp,
                source = TollRateSource.GATE,
                midPoint = charge.plaza.point,
                triggerDistanceM = atM,
                gateName = charge.plaza.label.ifBlank { null },
            )
        }
        val uncovered = steps.segments.filter { seg ->
            tapDistances.none { it >= seg.startDistanceM - COVER_MARGIN_M && it <= seg.endDistanceM + COVER_MARGIN_M }
        }
        return TollRoute((gates + uncovered).sortedBy { it.triggerDistanceM })
    }

    private const val COVER_MARGIN_M = 300.0

    private fun polylineLength(points: List<LatLon>): Double {
        var sum = 0.0
        for (i in 1 until points.size) sum += haversineM(points[i - 1], points[i])
        return sum
    }

    /** Step-text analysis: contiguous "Jalan tol" steps priced by Google, the catalog or Rp/km. */
    private fun analyzeSteps(route: RouteInfo, ratePerKmRp: Long): TollRoute {
        val points = route.points

        val steps = route.steps
        val ends = stepEnds(route, steps)
        val raw = mutableListOf<RawSegment>()
        var carriedName: String? = null
        val fallbackDescription = route.description
            .takeIf { isTollText(it) }
            ?.let { TollCatalog.match(listOf(it))?.displayName ?: TollCatalog.cleanDisplayName(it) }

        var activeSteps = mutableListOf<Pair<Int, Pair<Double, Double>>>()
        var activeName = ""
        fun flush() {
            if (activeSteps.isEmpty()) return
            val first = activeSteps.first()
            val last = activeSteps.last()
            val startM = first.second.first
            val endM = last.second.second
            if (endM - startM >= 50.0) {
                raw += RawSegment(activeName, startM, endM, endM - startM)
            }
            activeSteps = mutableListOf()
            activeName = ""
        }

        steps.forEachIndexed { index, step ->
            val text = buildString {
                append(step.instruction)
                if (step.road.isNotBlank() && !step.instruction.contains(step.road, ignoreCase = true)) {
                    append(' ')
                    append(step.road)
                }
            }
            if (!isTollText(text)) {
                flush()
                return@forEachIndexed
            }
            val explicit = extractRoadName(text)
                ?.let { TollCatalog.match(listOf(it))?.displayName ?: TollCatalog.cleanDisplayName(it) }
            val name = explicit
                ?: carriedName
                ?: fallbackDescription
                ?: "Jalan Tol"
            carriedName = name
            val startM = if (index == 0) 0.0 else ends[index - 1]
            val endM = ends[index]
            if (activeSteps.isNotEmpty() && activeName != name) flush()
            activeName = name
            activeSteps += index to (startM to endM)
        }
        flush()

        if (raw.isEmpty() && (route.usesToll || route.tollDistanceM > 0.0 || isTollText(route.description))) {
            val fallbackName = fallbackDescription
                ?: TollCatalog.match(listOf(route.description))?.displayName
                ?: if (isTollText(route.description)) TollCatalog.cleanDisplayName(route.description) else "Jalan Tol"
            val tollDist = route.tollDistanceM.takeIf { it > 0.0 } ?: route.distanceM
            raw += RawSegment(fallbackName, 0.0, route.distanceM, tollDist)
        }
        if (raw.isEmpty()) return TollRoute()

        val googleTotal = route.googleTollEstimateRp?.takeIf { it > 0L }
        val totalRawDistance = raw.sumOf { it.distanceM }.coerceAtLeast(1.0)
        var allocated = 0L
        val segments = raw.mapIndexed { index, seg ->
            val startM = seg.startM.coerceIn(0.0, route.distanceM)
            val endM = seg.endM.coerceIn(startM, route.distanceM)
            val midM = (startM + endM) / 2.0
            val mid = pointAtDistance(points, midM)
            val (rate, source) = when {
                googleTotal != null -> {
                    val share = if (index == raw.lastIndex) {
                        (googleTotal - allocated).coerceAtLeast(0L)
                    } else {
                        (googleTotal * (seg.distanceM / totalRawDistance)).roundToLong().coerceAtLeast(1L)
                    }
                    allocated += share
                    share to TollRateSource.GOOGLE
                }
                else -> localRate(seg.roadName, seg.distanceM, ratePerKmRp)
            }
            val trigger = (endM - TOLL_TRIGGER_BEFORE_END_M)
                .coerceAtLeast(startM + (endM - startM) * 0.5)
                .coerceAtMost(route.distanceM)
            TollSegment(
                id = "${TollCatalog.slug(seg.roadName)}-${(startM / 25.0).roundToLong()}-${(endM / 25.0).roundToLong()}",
                roadName = seg.roadName,
                startDistanceM = startM,
                endDistanceM = endM,
                distanceM = seg.distanceM,
                rateRp = rate,
                source = source,
                midPoint = mid,
                triggerDistanceM = trigger,
            )
        }
        return TollRoute(segments)
    }

    private fun localRate(roadName: String, distanceM: Double, ratePerKmRp: Long): Pair<Long, TollRateSource> {
        val rule = TollCatalog.match(listOf(roadName))
        if (rule != null) return rule.rateFor(distanceM) to TollRateSource.CATALOG
        if (ratePerKmRp > 0L) {
            val rate = estimateTollCostRp(distanceM, ratePerKmRp)
                ?.coerceAtLeast(500L) ?: 500L
            return rate to TollRateSource.PROFILE
        }
        val raw = (distanceM / 1000.0) * DEFAULT_FALLBACK_RATE_PER_KM_RP
        val rate = ((raw / 500.0).roundToLong() * 500L).coerceAtLeast(1_000L)
        return rate to TollRateSource.ESTIMATE
    }

    /** Toll sections whose exit-gate trigger lies between [previousTraveledM] and [traveledM]. */
    fun crossedTolls(
        tollRoute: TollRoute,
        previousTraveledM: Double?,
        traveledM: Double,
        chargedKeys: Set<String>,
        tripKey: String,
    ): List<TollSegment> {
        if (previousTraveledM == null || traveledM <= previousTraveledM) return emptyList()
        return tollRoute.segments.filter { seg ->
            val key = "$tripKey|${seg.paymentKey}"
            key !in chargedKeys &&
                previousTraveledM < seg.triggerDistanceM &&
                traveledM >= seg.triggerDistanceM
        }
    }

    private data class RawSegment(
        val roadName: String,
        val startM: Double,
        val endM: Double,
        val distanceM: Double,
    )

    private fun stepEnds(route: RouteInfo, steps: List<RouteStep>): DoubleArray {
        if (steps.isEmpty()) return DoubleArray(0)
        val ends = DoubleArray(steps.size)
        val sum = steps.sumOf { it.distanceM.coerceAtLeast(0.0) }
        if (sum > 1.0 && route.distanceM > 0.0) {
            val scale = route.distanceM / sum
            var acc = 0.0
            for (i in steps.indices) {
                acc += steps[i].distanceM.coerceAtLeast(0.0) * scale
                ends[i] = acc
            }
        } else {
            for (i in steps.indices) ends[i] = route.distanceM * (i + 1) / steps.size
        }
        ends[ends.lastIndex] = route.distanceM
        return ends
    }

    private fun pointAtDistance(points: List<LatLon>, distanceM: Double): LatLon {
        if (points.size < 2) return points.first()
        var left = distanceM.coerceAtLeast(0.0)
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            val len = haversineM(a, b)
            if (left <= len || i == points.size - 2) {
                val t = if (len <= 1e-6) 0.0 else (left / len).coerceIn(0.0, 1.0)
                return LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
            }
            left -= len
        }
        return points.last()
    }
}

internal data class TollTier(val maxKm: Double, val rateRp: Long)

internal data class TollRule(
    val id: String,
    val displayName: String,
    val keywords: List<String>,
    val tiers: List<TollTier>,
) {
    fun rateFor(distanceM: Double): Long {
        val km = distanceM / 1000.0
        return tiers.firstOrNull { km <= it.maxKm }?.rateRp ?: tiers.last().rateRp
    }
}

/**
 * Built-in Golongan I tariff catalog for common Indonesian toll roads, used where the plaza
 * catalog (TollNetwork) does not reach. Jabodetabek values follow the BPJT tariff table
 * (2026); the others are approximate. The profile's Rp/km fallback handles unlisted roads.
 */
internal object TollCatalog {

    private const val MAX = Double.MAX_VALUE

    // More specific routes (e.g. Cikampek-Palimanan) are listed before broader ones (Cikampek).
    private val rules: List<TollRule> = listOf(
        TollRule(
            "becakayu", "Tol Becakayu",
            listOf("becakayu", "bekasi cawang kampung melayu"),
            listOf(TollTier(7.0, 10_500), TollTier(9.5, 16_000), TollTier(12.5, 23_000), TollTier(MAX, 29_000)),
        ),
        TollRule(
            "jorr", "JORR",
            listOf("jorr", "outer ring road", "lingkar luar"),
            listOf(TollTier(MAX, 17_000)),
        ),
        TollRule(
            "dalam-kota", "Tol Dalam Kota",
            listOf("dalam kota", "cawang tomang", "cawang pluit"),
            listOf(TollTier(MAX, 11_000)),
        ),
        TollRule(
            "jagorawi", "Tol Jagorawi",
            listOf("jagorawi", "jakarta bogor ciawi"),
            listOf(TollTier(10.0, 5_000), TollTier(MAX, 7_500)),
        ),
        TollRule(
            "cikampek-palimanan", "Tol Cikampek-Palimanan",
            listOf("palimanan", "cikopo palimanan"),
            listOf(TollTier(30.0, 41_500), TollTier(60.0, 72_000), TollTier(MAX, 132_000)),
        ),
        TollRule(
            "pejagan-pemalang", "Tol Pejagan-Pemalang",
            listOf("pejagan pemalang"),
            listOf(TollTier(30.0, 28_000), TollTier(MAX, 60_000)),
        ),
        TollRule(
            "pemalang-batang", "Tol Pemalang-Batang",
            listOf("pemalang batang"),
            listOf(TollTier(20.0, 20_000), TollTier(MAX, 45_000)),
        ),
        TollRule(
            "batang-semarang", "Tol Batang-Semarang",
            listOf("batang semarang"),
            listOf(TollTier(30.0, 35_000), TollTier(MAX, 75_000)),
        ),
        TollRule(
            "jakarta-cikampek", "Tol Jakarta-Cikampek",
            listOf("jakarta cikampek", "cikampek"),
            listOf(TollTier(15.0, 12_000), TollTier(30.0, 27_000), TollTier(MAX, 35_000)),
        ),
        TollRule(
            "palikanci", "Tol Palikanci",
            listOf("palikanci", "kanci pejagan"),
            listOf(TollTier(MAX, 13_500)),
        ),
        TollRule(
            "jakarta-tangerang", "Tol Jakarta-Tangerang",
            listOf("jakarta tangerang"),
            listOf(TollTier(MAX, 8_500)),
        ),
        TollRule(
            "tangerang-merak", "Tol Tangerang-Merak",
            listOf("tangerang merak", "merak"),
            listOf(TollTier(10.0, 6_500), TollTier(30.0, 24_500), TollTier(60.0, 48_000), TollTier(MAX, 58_000)),
        ),
        TollRule(
            "sedyatmo", "Tol Sedyatmo",
            listOf("sedyatmo", "soekarno hatta", "bandara soekarno"),
            listOf(TollTier(MAX, 8_500)),
        ),
        TollRule(
            "kunciran-serpong", "Tol Kunciran-Serpong",
            listOf("kunciran serpong"),
            listOf(TollTier(5.0, 8_500), TollTier(7.0, 13_000), TollTier(MAX, 21_500)),
        ),
        TollRule(
            "kunciran-cengkareng", "Tol Cengkareng-Kunciran",
            listOf("kunciran cengkareng", "cengkareng batuceper kunciran", "cengkareng kunciran", "kunciran"),
            listOf(TollTier(5.0, 9_000), TollTier(10.0, 19_000), TollTier(MAX, 27_000)),
        ),
        TollRule(
            "serpong-cinere", "Tol Serpong-Cinere",
            listOf("serpong", "cinere serpong"),
            listOf(TollTier(4.0, 6_500), TollTier(7.0, 12_000), TollTier(MAX, 18_500)),
        ),
        TollRule(
            "cinere-jagorawi", "Tol Cinere-Jagorawi",
            listOf("cinere jagorawi", "cibubur", "jatikarya"),
            listOf(TollTier(8.0, 8_000), TollTier(15.0, 15_000), TollTier(MAX, 27_500)),
        ),
        TollRule(
            "cibitung-cilincing", "Tol Cibitung-Cilincing",
            listOf("cibitung cilincing", "cilincing"),
            listOf(TollTier(10.0, 16_500), TollTier(25.0, 35_000), TollTier(MAX, 68_500)),
        ),
        TollRule(
            "cipularang", "Tol Cipularang",
            listOf("cipularang"),
            listOf(TollTier(MAX, 45_000)),
        ),
        TollRule(
            "padaleunyi", "Tol Padaleunyi",
            listOf("padaleunyi", "pasteur", "baros"),
            listOf(TollTier(12.0, 3_500), TollTier(25.0, 10_500), TollTier(MAX, 17_000)),
        ),
        TollRule(
            "surabaya-gempol", "Tol Surabaya-Gempol",
            listOf("surabaya gempol", "gempol", "waru"),
            listOf(TollTier(10.0, 6_000), TollTier(25.0, 19_500), TollTier(MAX, 29_000)),
        ),
        TollRule(
            "belmera", "Tol Belmera",
            listOf("belmera", "belawan", "tanjung morawa"),
            listOf(TollTier(10.0, 4_500), TollTier(20.0, 7_500), TollTier(MAX, 9_000)),
        ),
        TollRule(
            "kualanamu", "Tol Kualanamu",
            listOf("kualanamu"),
            listOf(TollTier(10.0, 4_000), TollTier(20.0, 13_000), TollTier(MAX, 26_500)),
        ),
        TollRule(
            "bali-mandara", "Tol Bali Mandara",
            listOf("bali mandara", "nusa dua", "benoa"),
            listOf(TollTier(MAX, 15_000)),
        ),
    )

    fun match(texts: List<String>): TollRule? {
        val joined = normalize(texts.joinToString(" "))
        if (joined.isBlank()) return null
        return rules.firstOrNull { rule ->
            rule.keywords.any { keyword -> joined.contains(normalize(keyword)) }
        }
    }

    fun cleanDisplayName(raw: String): String {
        var s = raw.replace('\n', ' ').trim().trim('|', '.', ',', '-', '–')
        s = s.replace(Regex("(?i)^(?:jl\\.?|jalan)\\s+tol\\s+"), "")
        s = s.replace(Regex("(?i)^tol\\s+"), "")
        if (s.isBlank()) return "Jalan Tol"
        if (s.equals("jorr", ignoreCase = true)) return "JORR"
        return "Tol " + s.split(' ').joinToString(" ") { word ->
            if (word.any { it.isLetter() }) word.replaceFirstChar { it.uppercase() } else word
        }
    }

    fun slug(text: String): String =
        normalize(text).replace(' ', '-').ifBlank { "tol" }

    private fun normalize(text: String): String =
        text.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
}

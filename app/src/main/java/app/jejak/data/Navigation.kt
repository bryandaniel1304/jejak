package app.jejak.data

import kotlin.math.cos

/** Live guidance computed from a real OSRM route and the device's real GPS fixes. */
data class NavigationProgress(
    val traveledM: Double,
    val remainingM: Double,
    val remainingS: Double,
    val etaMs: Long,
    val nextInstruction: String,
    val nextDistanceM: Double,
    val nextType: String,
    val nextModifier: String,
    val nextStepIndex: Int,
    val currentStepIndex: Int,
    val distanceToRouteM: Double,
    val distanceToDestM: Double,
    val bearingDeg: Double,
    val snapped: LatLon,
    val offRoute: Boolean,
    val arrived: Boolean,
)

/** Guidance state shared by the phone UI and the Android Auto renderer. */
data class NavigationUiState(
    val destination: PlaceResult,
    val route: RouteInfo,
    val startedAt: Long,
    val progress: NavigationProgress? = null,
    val rerouting: Boolean = false,
    val rerouteError: String? = null,
    val reroutes: Int = 0,
    val speedKmh: Double = 0.0,
    /** Toll sections on the current route with their local Gol I tariff. */
    val tollRoute: TollRoute = TollRoute(),
    /** Most recent automatic Flazz toll deduction during this navigation. */
    val lastTollEvent: TollEvent? = null,
    /** Toll sections already paid in this navigation, so GPS drift cannot make them look unpaid. */
    val paidTollKeys: Set<String> = emptySet(),
)

/**
 * Pure turn-by-turn engine. Everything is derived from the route geometry and
 * the current real position — no simulated steps, no fake progress.
 */
object NavigationEngine {

    const val OFF_ROUTE_M = 50.0
    const val ARRIVE_ROUTE_M = 30.0
    const val ARRIVE_REMAINING_M = 60.0
    const val ARRIVE_DESTINATION_M = 30.0
    /** Snapping behind the last progress by more than this costs [BACK_WEIGHT] per meter. */
    const val BACK_SLACK_M = 25.0
    const val BACK_WEIGHT = 1.0

    /** Snapping ahead of the last progress by more than this costs [AHEAD_WEIGHT] per meter. */
    const val AHEAD_SLACK_M = 150.0
    const val AHEAD_WEIGHT = 0.1

    /** The continuity penalty never exceeds this many meters of distance. */
    const val MAX_PENALTY_M = 40.0
    const val MIN_ZOOM_FOR_FOLLOW = 16.8

    /** Nearest point on a route, measured locally in metres. */
    private data class Snap(
        val segment: Int,
        val t: Double,
        val snapped: LatLon,
        val distanceM: Double,
        val traveledM: Double,
    )

    private fun cumulative(points: List<LatLon>): DoubleArray {
        val out = DoubleArray(points.size)
        for (i in 1 until points.size) {
            out[i] = out[i - 1] + haversineM(points[i - 1], points[i])
        }
        return out
    }

    /**
     * Projects [fix] onto the route. Without history the nearest point wins. With the previous
     * progress, points far behind it, or far ahead of it, cost extra: on a divided road with a
     * U-turn ("putar balik") both carriageways run 10–20 m apart, and GPS drift must not make
     * the car hop to the other side (skipping or repeating the U-turn).
     */
    private fun snap(
        points: List<LatLon>,
        cum: DoubleArray,
        fix: LatLon,
        previousTraveledM: Double?,
    ): Snap? {
        if (points.size < 2) return null
        var best: Snap? = null
        var bestCost = Double.MAX_VALUE
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            val midLat = Math.toRadians((a.lat + b.lat) / 2.0)
            val mPerLat = 111_320.0
            val mPerLon = 111_320.0 * cos(midLat).coerceAtLeast(0.05)
            val bx = (b.lon - a.lon) * mPerLon
            val by = (b.lat - a.lat) * mPerLat
            val px = (fix.lon - a.lon) * mPerLon
            val py = (fix.lat - a.lat) * mPerLat
            val len2 = bx * bx + by * by
            val t = if (len2 <= 1e-9) 0.0 else ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
            val snapped = LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
            val dist = haversineM(fix, snapped)
            val traveled = cum[i] + (cum[i + 1] - cum[i]) * t
            val cost = dist + continuityPenalty(traveled, previousTraveledM)
            if (cost < bestCost) {
                bestCost = cost
                best = Snap(i, t, snapped, dist, traveled)
            }
        }
        return best
    }

    private fun continuityPenalty(traveledM: Double, previousTraveledM: Double?): Double {
        val prev = previousTraveledM ?: return 0.0
        val delta = traveledM - prev
        val penalty = when {
            delta < -BACK_SLACK_M -> (-delta - BACK_SLACK_M) * BACK_WEIGHT
            delta > AHEAD_SLACK_M -> (delta - AHEAD_SLACK_M) * AHEAD_WEIGHT
            else -> 0.0
        }
        // Capped: enough to pick the right carriageway, never enough to hold the car on a
        // wrong stretch when the road it is really on is clearly nearer.
        return penalty.coerceAtMost(MAX_PENALTY_M)
    }

    private fun stepEnds(route: RouteInfo): DoubleArray {
        val steps = route.steps
        if (steps.isEmpty()) return DoubleArray(0)
        val sum = steps.sumOf { it.distanceM.coerceAtLeast(0.0) }
        val scale = if (sum > 1.0) route.distanceM / sum else 0.0
        val ends = DoubleArray(steps.size)
        var acc = 0.0
        for (i in steps.indices) {
            acc += steps[i].distanceM.coerceAtLeast(0.0) * scale
            ends[i] = acc
        }
        if (sum <= 1.0) {
            // No usable step distances: distribute evenly so guidance still advances.
            for (i in steps.indices) ends[i] = route.distanceM * (i + 1) / steps.size
        }
        ends[ends.lastIndex] = route.distanceM
        return ends
    }

    fun evaluate(
        route: RouteInfo,
        fix: LatLon,
        previousTraveledM: Double? = null,
        accuracyM: Float = 0f,
        nowMs: Long = System.currentTimeMillis(),
    ): NavigationProgress? {
        val points = route.points
        if (points.size < 2) return null
        val cum = cumulative(points)
        val total = cum.last()
        if (total <= 0.0) return null
        val s = snap(points, cum, fix, previousTraveledM) ?: return null
        val traveled = s.traveledM.coerceIn(0.0, total)
        val remaining = (total - traveled).coerceAtLeast(0.0)
        val dest = points.last()
        val distanceToDest = haversineM(fix, dest)
        val threshold = (OFF_ROUTE_M + accuracyM * 0.5).coerceIn(OFF_ROUTE_M, 120.0)
        // Arrival: on the route at its end, within 30 m of the road end, or within
        // 30 m of the destination pin itself (e.g. a place inside a pedestrian park).
        val arrived = (s.distanceM <= ARRIVE_ROUTE_M && remaining <= ARRIVE_REMAINING_M) ||
            distanceToDest <= ARRIVE_DESTINATION_M
        val offRoute = !arrived && s.distanceM > threshold

        val steps = route.steps
        val ends = stepEnds(route)
        var current = steps.indices.firstOrNull { traveled < ends[it] - 0.01 } ?: steps.lastIndex.coerceAtLeast(0)
        var nextIndex = current
        var nextDistance: Double
        var instruction: String
        var nextType: String
        var nextModifier: String
        if (steps.isEmpty()) {
            nextIndex = 0
            nextDistance = remaining
            instruction = if (arrived) "Tiba di tujuan" else "Ikuti rute sampai tujuan"
            nextType = if (arrived) "arrive" else "continue"
            nextModifier = "straight"
        } else if (current >= steps.lastIndex) {
            val lastStep = steps.last()
            val isArriveStep = lastStep.type == "arrive" || lastStep.instruction.contains("Tiba", ignoreCase = true)
            current = steps.lastIndex
            nextIndex = steps.lastIndex
            nextDistance = remaining
            if (steps.size == 1 && !isArriveStep) {
                // A single non-arrival step (e.g. simple route): keep guiding along it.
                instruction = lastStep.instruction
                nextType = lastStep.type.ifBlank { "continue" }
                nextModifier = lastStep.modifier
            } else {
                instruction = if (isArriveStep) lastStep.instruction else "Tiba di tujuan"
                nextType = "arrive"
                nextModifier = ""
            }
        } else {
            nextIndex = current + 1
            nextDistance = (ends[current] - traveled).coerceAtLeast(0.0)
            val step = steps[nextIndex]
            instruction = step.instruction
            nextType = step.type
            nextModifier = step.modifier
        }

        val a = points[s.segment]
        val b = points[s.segment + 1]
        val bearing = if (s.segment < points.size - 1) bearingDegrees(a, b) else bearingDegrees(a, dest)
        val frac = if (total > 0) remaining / total else 0.0
        val remainingS = route.durationS * frac

        return NavigationProgress(
            traveledM = traveled,
            remainingM = remaining,
            remainingS = remainingS,
            etaMs = nowMs + (remainingS * 1000.0).toLong(),
            nextInstruction = if (arrived) "Tiba di tujuan" else instruction,
            nextDistanceM = nextDistance,
            nextType = if (arrived) "arrive" else nextType,
            nextModifier = nextModifier,
            nextStepIndex = nextIndex,
            currentStepIndex = current,
            distanceToRouteM = s.distanceM,
            distanceToDestM = distanceToDest,
            bearingDeg = bearing,
            snapped = s.snapped,
            offRoute = offRoute,
            arrived = arrived,
        )
    }

    /** The car is drawn on the road (not at the raw fix) when it is this close to the route. */
    const val SNAP_DISPLAY_M = 40.0

    /**
     * Where to draw the car while navigating. Like Google Maps, it sits on the route while the
     * driver follows it, so GPS drift does not wobble it beside the road; once off route (or
     * arrived) it shows the real position.
     */
    fun displayPosition(progress: NavigationProgress?, fix: LatLon?): LatLon? {
        if (progress != null && snapsToRoute(progress)) return progress.snapped
        return fix ?: progress?.snapped
    }

    fun snapsToRoute(progress: NavigationProgress): Boolean =
        !progress.offRoute && !progress.arrived && progress.distanceToRouteM <= SNAP_DISPLAY_M

    /** Part of the route already travelled, ending at the snapped position. */
    fun traveledPoints(points: List<LatLon>, traveledM: Double, snapped: LatLon?): List<LatLon> {
        if (points.size < 2 || traveledM <= 0.0) return emptyList()
        val cum = cumulative(points)
        val out = mutableListOf<LatLon>()
        for (i in points.indices) {
            if (cum[i] < traveledM - 0.5) out += points[i]
        }
        if (snapped != null) out += snapped else if (out.isEmpty()) out += points.first()
        return out
    }

    /** Part of the route still ahead, starting at the snapped position. */
    fun remainingPoints(points: List<LatLon>, traveledM: Double, snapped: LatLon?): List<LatLon> {
        if (points.size < 2) return points
        val cum = cumulative(points)
        val out = mutableListOf<LatLon>()
        if (snapped != null) out += snapped
        for (i in points.indices) {
            if (cum[i] > traveledM + 0.5) out += points[i]
        }
        if (out.isEmpty()) out += points.last()
        return out
    }

    fun formatRemainingDistance(m: Double): String = formatDistance(m)
}

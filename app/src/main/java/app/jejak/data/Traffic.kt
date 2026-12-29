package app.jejak.data

/** Google Routes traffic speed over a range of polyline point indices. */
data class TrafficInterval(
    val startIndex: Int,
    val endIndex: Int,
    /** "NORMAL", "SLOW" or "TRAFFIC_JAM". */
    val speed: String,
)

data class TrafficSegment(
    val points: List<LatLon>,
    val speed: String,
)

object Traffic {
    const val NORMAL = "NORMAL"
    const val SLOW = "SLOW"
    const val JAM = "TRAFFIC_JAM"

    /**
     * Splits route geometry into contiguous colored runs (normal / slow / jam) using Google's
     * speedReadingIntervals. When [traveledM] is given, only the part ahead of the car is returned,
     * starting at the snapped position.
     */
    fun segments(
        points: List<LatLon>,
        intervals: List<TrafficInterval>,
        traveledM: Double? = null,
        snapped: LatLon? = null,
    ): List<TrafficSegment> {
        if (points.size < 2) return emptyList()
        val cum = DoubleArray(points.size)
        for (i in 1 until points.size) cum[i] = cum[i - 1] + haversineM(points[i - 1], points[i])
        val out = mutableListOf<TrafficSegment>()
        var currentSpeed: String? = null
        var currentPts = mutableListOf<LatLon>()
        var lastKnownSpeed = NORMAL
        for (i in 0 until points.size - 1) {
            if (traveledM != null && cum[i + 1] <= traveledM + 0.5) continue
            val found = intervals.firstOrNull { i >= it.startIndex && i < it.endIndex }?.speed
            if (found != null) lastKnownSpeed = found.uppercase()
            val speed = found?.uppercase() ?: lastKnownSpeed
            val a = if (traveledM != null && snapped != null && cum[i] < traveledM - 0.5) snapped else points[i]
            val b = points[i + 1]
            if (currentSpeed == null || currentSpeed != speed || currentPts.isEmpty()) {
                if (currentPts.size >= 2 && currentSpeed != null) out += TrafficSegment(currentPts.toList(), currentSpeed!!)
                currentSpeed = speed
                currentPts = mutableListOf(a, b)
            } else {
                if (currentPts.last() != a) currentPts += a
                currentPts += b
            }
        }
        if (currentPts.size >= 2 && currentSpeed != null) out += TrafficSegment(currentPts.toList(), currentSpeed!!)
        return out
    }
}

package app.jejak.data

import kotlin.math.max

/**
 * Pure, unit-testable trip recording rules. Every rule exists to keep the
 * recorded journey honest: GPS noise must not inflate distance or top speed.
 */
object TripRecorder {

    /** Fixes with worse accuracy than this are ignored once a trip is anchored. */
    const val MAX_ACCURACY_M = 40f

    /** Movement below this is treated as standing still (no new point appended). */
    const val MIN_MOVE_M = 3.0

    /** Jitter within a fix's accuracy counts as standing still, up to this many meters. */
    const val MAX_STILL_M = 10.0

    /** A gap longer than this between fixes is not counted as travel distance. */
    const val MAX_GAP_MS = 120_000L

    /** Faster than this between two fixes is physically implausible on a road. */
    const val MAX_PLAUSIBLE_KMH = 320.0

    /** Score used for picking the best recent fix for the live location dot. */
    fun betterFix(current: LocationFix?, candidate: LocationFix): LocationFix {
        if (current == null) return candidate
        val newer = candidate.timeMs - current.timeMs
        // A much more accurate fix wins even if slightly older (<= 15 s).
        if (newer < -15_000L) return current
        if (candidate.accuracyM + 5f < current.accuracyM && newer > -15_000L) return candidate
        return if (candidate.timeMs >= current.timeMs) candidate else current
    }

    /** Adds a real GPS fix to the active trip. Returns the same instance if rejected. */
    fun ingest(active: ActiveTrip, point: TrackPoint): ActiveTrip {
        val speedRaw = point.speedKmh.coerceAtLeast(0.0).coerceAtMost(MAX_PLAUSIBLE_KMH)
        val clean = point.copy(speedKmh = speedRaw)

        val last = active.points.lastOrNull()
        if (last == null) {
            // Never anchor a trip on a coarse network fix: wait for a real GPS fix.
            if (clean.accuracyM > MAX_ACCURACY_M) return active
            return active.copy(
                points = listOf(clean),
                currentSpeedKmh = speedRaw,
                maxSpeedKmh = speedRaw,
                avgSpeedKmh = 0.0,
                lastAccuracyM = clean.accuracyM,
            )
        }

        val dt = clean.t - last.t
        if (dt <= 0L) return active

        val seg = haversineM(LatLon(last.lat, last.lon), LatLon(clean.lat, clean.lon))
        val derivedKmh = (seg / (dt / 1000.0)) * 3.6

        // Poor-accuracy fix that "teleports" less than its own error radius: noise.
        if (clean.accuracyM > MAX_ACCURACY_M && seg < clean.accuracyM) {
            return active.copy(lastAccuracyM = clean.accuracyM)
        }

        // Standing still: movement within the fix's own error circle (3–10 m) is GPS jitter,
        // e.g. in a traffic jam. Keep the anchor, only refresh live speed/accuracy.
        val stillM = max(MIN_MOVE_M, minOf(clean.accuracyM.toDouble(), MAX_STILL_M))
        if (seg < stillM) {
            return active.copy(
                currentSpeedKmh = if (speedRaw > 0.5) speedRaw else 0.0,
                lastAccuracyM = clean.accuracyM,
            )
        }

        val gap = dt > MAX_GAP_MS

        // Implausible jump without a GPS gap: reject as outlier.
        if (!gap && derivedKmh > MAX_PLAUSIBLE_KMH && speedRaw <= 1.0) return active

        val speed = when {
            speedRaw > 0.5 -> speedRaw
            gap -> 0.0
            else -> derivedKmh.coerceAtMost(MAX_PLAUSIBLE_KMH)
        }

        val addedDistance = if (gap) 0.0 else seg
        val newDistance = active.distanceM + addedDistance
        val newMax = max(active.maxSpeedKmh, if (gap) 0.0 else speed)
        val firstT = active.points.first().t
        return active.copy(
            points = active.points + clean,
            distanceM = newDistance,
            currentSpeedKmh = speed,
            maxSpeedKmh = newMax,
            avgSpeedKmh = avgSpeedKmh(newDistance, firstT, clean.t),
            lastAccuracyM = clean.accuracyM,
        )
    }

    /** Freezes an active trip into a finished [Trip] (or null when nothing was recorded). */
    fun finish(active: ActiveTrip, endedAt: Long, endName: String? = null): Trip? {
        if (active.points.isEmpty()) return null
        val lastT = active.points.last().t
        val end = max(endedAt, lastT)
        val firstT = active.points.first().t
        return Trip(
            id = active.id,
            startedAt = active.startedAt,
            endedAt = end,
            points = active.points,
            distanceM = active.distanceM,
            maxSpeedKmh = active.maxSpeedKmh,
            avgSpeedKmh = avgSpeedKmh(active.distanceM, firstT, lastT),
            startName = active.startName,
            endName = endName ?: active.startName,
            destinationName = active.destinationName,
            vehicleId = active.vehicleId,
        )
    }

    fun avgSpeedKmh(distanceM: Double, firstMs: Long, lastMs: Long): Double {
        val span = lastMs - firstMs
        if (span <= 0L || distanceM <= 0.0) return 0.0
        return (distanceM / (span / 1000.0)) * 3.6
    }
}

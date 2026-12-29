package app.jejak.data

import kotlin.math.max

/**
 * Decides which raw location fixes Jejak trusts, before they reach the trip recorder or the
 * navigation engine.
 *
 * Jejak listens to several providers at once (gps, fused, network). In a car they deliver
 * interleaved streams: precise 1 Hz GPS fixes (accuracy 0.5–3 m) plus occasional network fixes
 * (25–130 m) and a second precise stream that can sit 10–20 m off the first. Taken together the
 * position zig-zags: every stray fix jumps tens of meters away and straight back, which adds
 * phantom distance to the trip and makes navigation think the car left the route.
 *
 * Rules, in order:
 * 1. Fixes worse than [MAX_ACCURACY_M], or not newer than the last accepted fix, are dropped.
 * 2. While precise fixes keep coming, a much coarser fix is dropped.
 * 3. Once a provider delivers precise fixes, only that provider is used until it falls silent.
 * 4. A jump the car cannot have made (beyond both fixes' error radius, faster than the reported
 *    speed allows) is dropped, unless jumps keep coming or there was a long pause, in which
 *    case the new position is accepted as the truth (e.g. leaving a tunnel).
 */
class FixFilter(
    /** How long after the last precise fix coarser ones stay out (see [PRECISE_FRESH_MS]). */
    private val preciseFreshMs: Long = PRECISE_FRESH_MS,
) {

    data class Fix(
        val lat: Double,
        val lon: Double,
        val timeMs: Long,
        val accuracyM: Float,
        val speedKmh: Double = 0.0,
        val provider: String = "",
    )

    enum class Verdict { ACCEPTED, TOO_COARSE, STALE, COARSE_WHILE_PRECISE, OTHER_PROVIDER, IMPLAUSIBLE_JUMP }

    private var last: Fix? = null
    private var lockedProvider: String? = null
    private var lockedLastMs = 0L
    private var lastPreciseMs = Long.MIN_VALUE
    private var lastPreciseAccuracy = 0f
    private var jumpStreak = 0

    /** Speed measured between the last two accepted fixes, for fixes that carry no speed. */
    private var derivedKmh = 0.0

    fun reset() {
        last = null
        lockedProvider = null
        lockedLastMs = 0L
        lastPreciseMs = Long.MIN_VALUE
        lastPreciseAccuracy = 0f
        jumpStreak = 0
        derivedKmh = 0.0
    }

    fun accept(fix: Fix): Boolean = check(fix) == Verdict.ACCEPTED

    fun check(fix: Fix): Verdict {
        val accuracy = if (fix.accuracyM.isNaN() || fix.accuracyM < 0f) MAX_ACCURACY_M + 1f else fix.accuracyM
        if (accuracy > MAX_ACCURACY_M) return Verdict.TOO_COARSE
        val prev = last
        if (prev != null && fix.timeMs <= prev.timeMs) return Verdict.STALE

        val preciseFlowing = lastPreciseMs != Long.MIN_VALUE && fix.timeMs - lastPreciseMs <= preciseFreshMs
        if (preciseFlowing && accuracy > max(COARSE_M, lastPreciseAccuracy * 3f)) return Verdict.COARSE_WHILE_PRECISE

        val locked = lockedProvider
        if (locked != null && fix.provider != locked && fix.timeMs - lockedLastMs < PROVIDER_SILENT_MS) {
            return Verdict.OTHER_PROVIDER
        }

        if (prev != null) {
            val dtMs = fix.timeMs - prev.timeMs
            if (dtMs < REANCHOR_GAP_MS && jumpStreak < REANCHOR_AFTER_JUMPS) {
                val dist = haversineM(LatLon(prev.lat, prev.lon), LatLon(fix.lat, fix.lon))
                // Only the part of the move that both error circles cannot explain counts.
                val unexplained = (dist - accuracy - prev.accuracyM).coerceAtLeast(0.0)
                val impliedKmh = unexplained / (dtMs / 1000.0) * 3.6
                val allowedKmh = maxOf(fix.speedKmh, prev.speedKmh, derivedKmh) * 1.5 + JUMP_SLACK_KMH
                if (unexplained > MIN_JUMP_M && impliedKmh > allowedKmh) {
                    jumpStreak++
                    return Verdict.IMPLAUSIBLE_JUMP
                }
            }
        }

        jumpStreak = 0
        if (prev != null) {
            val dtS = (fix.timeMs - prev.timeMs) / 1000.0
            val moved = haversineM(LatLon(prev.lat, prev.lon), LatLon(fix.lat, fix.lon))
            derivedKmh = if (dtS in 0.5..REANCHOR_GAP_MS / 1000.0) moved / dtS * 3.6 else 0.0
        }
        last = fix.copy(accuracyM = accuracy)
        if (accuracy <= PRECISE_M) {
            lastPreciseMs = fix.timeMs
            lastPreciseAccuracy = accuracy
            if (locked == null || fix.provider != locked) lockedProvider = fix.provider
        }
        if (fix.provider == lockedProvider) lockedLastMs = fix.timeMs
        return Verdict.ACCEPTED
    }

    companion object {
        /** Worse than this is useless for a car on a road. */
        const val MAX_ACCURACY_M = 150f

        /** A fix this accurate counts as "precise" (real GPS). */
        const val PRECISE_M = 12f

        /** While precise fixes arrive, fixes coarser than this (or 3x the precise accuracy) are dropped. */
        const val COARSE_M = 15f

        /** How long the last precise fix keeps coarse ones out, for the live position. */
        const val PRECISE_FRESH_MS = 10_000L

        /**
         * The same for a recorded trip: a straight line from the last GPS fix to the next one
         * follows the road far better than a zig-zag through 30–130 m network fixes.
         */
        const val TRACK_PRECISE_FRESH_MS = 60_000L

        /** A locked provider silent this long lets another provider take over. */
        const val PROVIDER_SILENT_MS = 3_000L

        /** Jumps smaller than this (beyond the error circles) are never treated as implausible. */
        const val MIN_JUMP_M = 8.0

        /** Speed headroom on top of 1.5x the reported speed before a move counts as a jump. */
        const val JUMP_SLACK_KMH = 40.0

        /** After a pause this long the next fix is accepted wherever it is. */
        const val REANCHOR_GAP_MS = 15_000L

        /** After this many jumps in a row the new position is accepted as the truth. */
        const val REANCHOR_AFTER_JUMPS = 4
    }
}

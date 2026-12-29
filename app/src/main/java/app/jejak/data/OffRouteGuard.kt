package app.jejak.data

/**
 * Turns the navigation engine's per-fix "too far from the route" answer into a decision that
 * holds up: the car only counts as off route after several trusted fixes in a row, over a few
 * seconds, agree. A single stray fix (or a coarse one) no longer triggers a reroute.
 */
class OffRouteGuard(
    private val confirmFixes: Int = CONFIRM_FIXES,
    private val confirmMs: Long = CONFIRM_MS,
) {
    private var firstOffMs = 0L
    private var offFixes = 0

    fun reset() {
        firstOffMs = 0L
        offFixes = 0
    }

    /**
     * @param farFromRoute the engine's raw answer for this fix
     * @param distanceToRouteM how far the fix is from the route
     * @param accuracyM the fix's accuracy; coarse fixes neither confirm nor clear the state
     * @return true once the car is confirmed to have left the route
     */
    fun update(farFromRoute: Boolean, distanceToRouteM: Double, accuracyM: Float, nowMs: Long): Boolean {
        if (accuracyM > MAX_TRUSTED_ACCURACY_M) return false
        if (!farFromRoute) {
            reset()
            return false
        }
        if (offFixes == 0) firstOffMs = nowMs
        offFixes++
        // Clearly on another road: two fixes are enough.
        if (distanceToRouteM >= FAR_M && offFixes >= 2) return true
        return offFixes >= confirmFixes && nowMs - firstOffMs >= confirmMs
    }

    companion object {
        const val CONFIRM_FIXES = 3
        const val CONFIRM_MS = 4_000L
        const val FAR_M = 150.0

        /** Fixes less accurate than this are not used to decide anything about the route. */
        const val MAX_TRUSTED_ACCURACY_M = 35f
    }
}

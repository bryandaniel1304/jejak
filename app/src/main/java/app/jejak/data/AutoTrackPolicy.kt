package app.jejak.data

/**
 * Rules for fully automatic trip tracking:
 * - idle: watch a slow location stream, start a trip when the phone really moves away;
 * - active: record at road speed; a trip ends only after the phone has stayed at
 *   one place without meaningful movement for 15 minutes;
 * - after ending, idle watching continues and the next movement starts a new trip.
 */
object AutoTrackPolicy {

    /** A trip is closed after this long without real movement. */
    const val STATIONARY_TIMEOUT_MS = 15 * 60 * 1000L

    /** Displacement from the idle anchor that counts as "started moving". */
    const val START_MOVE_M = 45.0

    /** Within an active trip, moving this far from the still-anchor resets the idle timer. */
    const val STILL_MOVE_M = 25.0

    /** Idle anchor slowly follows drift when parked for a long time. */
    const val ANCHOR_REBASE_MS = 5 * 60 * 1000L

    /** Idle stream interval and active recording interval (ms). */
    const val IDLE_INTERVAL_MS = 8_000L
    const val ACTIVE_INTERVAL_MS = 1_000L

    /**
     * Idle start threshold: 45 m on precise GPS, wider when the only fix is a
     * coarse network location, capped so walking still triggers a trip.
     */
    fun startThresholdM(accuracyM: Float): Double {
        val acc = if (accuracyM <= 0f) 10.0 else accuracyM.toDouble()
        return (START_MOVE_M + acc * 0.4).coerceIn(START_MOVE_M, 90.0)
    }

    /**
     * Auto tracking only runs when the phone is connected to Android Auto
     * (projection or native) AND the user's manual auto-track switch is on.
     */
    fun shouldTrack(aaConnected: Boolean, manualEnabled: Boolean): Boolean = aaConnected && manualEnabled

    /** Is the fix far enough from the idle anchor to count as movement? */
    fun hasStartedMoving(anchor: LatLon, fix: LatLon, accuracyM: Float): Boolean =
        haversineM(anchor, fix) > startThresholdM(accuracyM)

    /** Within an active trip: did the user move far enough to reset the stationary timer? */
    fun movedEnough(stillAnchor: LatLon, fix: LatLon): Boolean =
        haversineM(stillAnchor, fix) >= STILL_MOVE_M

    /** Should the active trip be closed now? */
    fun shouldFinish(lastMovementAtMs: Long, nowMs: Long, timeoutMs: Long = STATIONARY_TIMEOUT_MS): Boolean =
        nowMs - lastMovementAtMs >= timeoutMs

    /** Idle anchor may be nudged toward the current fix after a long park (GPS drift). */
    fun shouldRebaseAnchor(anchorSetAtMs: Long, nowMs: Long): Boolean =
        nowMs - anchorSetAtMs >= ANCHOR_REBASE_MS

    /**
     * How often the watchdog alarm checks that the tracker is still alive, so a tracker killed
     * by the system comes back within this long. 60 s stays inside Android's allow-while-idle
     * alarm quota (72 per hour).
     */
    const val WATCHDOG_INTERVAL_MS = 60_000L

    /** While recording, live distance and speed in the ongoing notification refresh at most this often. */
    const val NOTIFICATION_LIVE_UPDATE_MS = 10_000L

    /**
     * Should the periodic tick re-post the ongoing notification? Never when what it shows is
     * unchanged; at once when the title (the tracking state) changed; otherwise, for live distance
     * and speed, only after [NOTIFICATION_LIVE_UPDATE_MS] since the last post.
     */
    fun shouldRepostNotification(
        lastTitle: String?,
        lastText: String?,
        title: String,
        text: String,
        sinceLastPostMs: Long,
    ): Boolean = when {
        title != lastTitle -> true
        text == lastText -> false
        else -> sinceLastPostMs >= NOTIFICATION_LIVE_UPDATE_MS
    }

    /** Great-circle distance label helper for the UI ("mulai bergerak setelah X m"). */
    fun movementLabel(anchor: LatLon, fix: LatLon): String = formatDistance(haversineM(anchor, fix))
}

package app.jejak

import app.jejak.data.AutoTrackPolicy
import app.jejak.data.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoTrackPolicyTest {

    private val monas = LatLon(-6.1754, 106.8272)

    @Test
    fun stationaryTimeoutIsFifteenMinutes() {
        assertEquals(15 * 60 * 1000L, AutoTrackPolicy.STATIONARY_TIMEOUT_MS)
    }

    @Test
    fun autoTrackOnlyRunsWithAndroidAutoAndManualSwitchOn() {
        assertTrue(AutoTrackPolicy.shouldTrack(aaConnected = true, manualEnabled = true))
        assertFalse(AutoTrackPolicy.shouldTrack(aaConnected = false, manualEnabled = true))
        assertFalse(AutoTrackPolicy.shouldTrack(aaConnected = true, manualEnabled = false))
        assertFalse(AutoTrackPolicy.shouldTrack(aaConnected = false, manualEnabled = false))
    }

    @Test
    fun tripFinishesOnlyAfterFifteenMinutesWithoutMovement() {
        val t0 = 1_000_000L
        assertFalse(AutoTrackPolicy.shouldFinish(t0, t0 + 14 * 60 * 1000L))
        assertFalse(AutoTrackPolicy.shouldFinish(t0, t0 + AutoTrackPolicy.STATIONARY_TIMEOUT_MS - 1))
        assertTrue(AutoTrackPolicy.shouldFinish(t0, t0 + AutoTrackPolicy.STATIONARY_TIMEOUT_MS))
    }

    @Test
    fun movingAwayFromIdleAnchorStartsTrip() {
        // ~111 m north: clearly away from the parked place.
        val moved = LatLon(-6.1744, 106.8272)
        assertTrue(AutoTrackPolicy.hasStartedMoving(monas, moved, accuracyM = 8f))
        // ~11 m drift while parked: not a trip.
        val drift = LatLon(-6.1753, 106.8272)
        assertFalse(AutoTrackPolicy.hasStartedMoving(monas, drift, accuracyM = 10f))
    }

    @Test
    fun coarseAccuracyNeedsMoreMovementButIsCapped() {
        val medium = LatLon(-6.17477, 106.8272) // ~70 m
        assertTrue(AutoTrackPolicy.hasStartedMoving(monas, medium, accuracyM = 15f))
        assertFalse(AutoTrackPolicy.hasStartedMoving(monas, medium, accuracyM = 80f))
        assertEquals(90.0, AutoTrackPolicy.startThresholdM(900f), 0.001)
    }

    @Test
    fun stillMovementThresholdResetsStationaryTimer() {
        val nearby = LatLon(-6.1752, 106.8272) // ~22 m
        val far = LatLon(-6.1751, 106.8272) // ~33 m
        assertFalse(AutoTrackPolicy.movedEnough(monas, nearby))
        assertTrue(AutoTrackPolicy.movedEnough(monas, far))
    }

    @Test
    fun watchdogBringsTrackerBackWithinAMinuteAndStaysInAlarmQuota() {
        assertTrue(AutoTrackPolicy.WATCHDOG_INTERVAL_MS <= 60_000L)
        // Android allows 72 allow-while-idle alarms per app per hour.
        assertTrue(60 * 60 * 1000L / AutoTrackPolicy.WATCHDOG_INTERVAL_MS <= 72)
    }

    @Test
    fun notificationIsNotRepostedWhileUnchanged() {
        val title = "Menunggu Android Auto"
        val text = "Auto-track hanya aktif saat HP terhubung ke Android Auto."
        assertFalse(AutoTrackPolicy.shouldRepostNotification(title, text, title, text, 2_000L))
        assertFalse(AutoTrackPolicy.shouldRepostNotification(title, text, title, text, 60 * 60 * 1000L))
    }

    @Test
    fun notificationRepostsAtOnceWhenTrackingStateChanges() {
        assertTrue(AutoTrackPolicy.shouldRepostNotification("Menunggu Android Auto", "a", "Jejak auto-track aktif", "b", 0L))
        assertTrue(AutoTrackPolicy.shouldRepostNotification(null, null, "Jejak auto-track aktif", "b", 0L))
    }

    @Test
    fun liveDistanceAndSpeedRefreshAtMostEveryTenSeconds() {
        val title = "Merekam perjalanan otomatis"
        val live = AutoTrackPolicy.NOTIFICATION_LIVE_UPDATE_MS
        assertFalse(AutoTrackPolicy.shouldRepostNotification(title, "1,2 km · 40 km/j", title, "1,3 km · 42 km/j", live - 1))
        assertTrue(AutoTrackPolicy.shouldRepostNotification(title, "1,2 km · 40 km/j", title, "1,3 km · 42 km/j", live))
    }

    @Test
    fun idleAnchorRebasesAfterFiveMinutes() {
        assertFalse(AutoTrackPolicy.shouldRebaseAnchor(0L, AutoTrackPolicy.ANCHOR_REBASE_MS - 1))
        assertTrue(AutoTrackPolicy.shouldRebaseAnchor(0L, AutoTrackPolicy.ANCHOR_REBASE_MS))
    }
}

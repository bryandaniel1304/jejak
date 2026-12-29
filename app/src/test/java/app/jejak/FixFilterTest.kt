package app.jejak

import app.jejak.data.FixFilter
import app.jejak.data.FixFilter.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FixFilterTest {

    private val mPerDegLat = 111_195.0
    private val lon = 106.65

    /** A fix [northM] meters north of the origin, [eastM] meters east. */
    private fun fix(
        northM: Double,
        tMs: Long,
        acc: Float = 1.0f,
        kmh: Double = 34.0,
        provider: String = "gps",
        eastM: Double = 0.0,
    ) = FixFilter.Fix(
        lat = -6.2 + northM / mPerDegLat,
        lon = lon + eastM / (mPerDegLat * Math.cos(Math.toRadians(-6.2))),
        timeMs = tMs,
        accuracyM = acc,
        speedKmh = kmh,
        provider = provider,
    )

    @Test
    fun steadyDrivingIsAllAccepted() {
        val f = FixFilter()
        // 100 km/h, one precise fix per second.
        for (i in 0..60) {
            assertEquals(Verdict.ACCEPTED, f.check(fix(i * 27.8, 1_000L * i, kmh = 100.0)))
        }
    }

    @Test
    fun interleavedNetworkFixIsDroppedWhilePreciseGpsFlows() {
        // Recorded on a real drive: 1 m GPS fixes every second, plus a 20 m network fix with
        // no speed, 23 m beside the road. Before the filter it added ~47 m of phantom distance.
        val f = FixFilter()
        assertEquals(Verdict.ACCEPTED, f.check(fix(0.0, 0L)))
        assertEquals(Verdict.ACCEPTED, f.check(fix(9.3, 1_000L)))
        val stray = f.check(fix(15.0, 1_995L, acc = 20.38f, kmh = 0.0, provider = "network", eastM = 22.0))
        assertEquals(Verdict.COARSE_WHILE_PRECISE, stray)
        assertEquals(Verdict.ACCEPTED, f.check(fix(18.6, 2_000L)))
    }

    @Test
    fun secondPreciseProviderCannotZigZagThePosition() {
        val f = FixFilter()
        assertEquals(Verdict.ACCEPTED, f.check(fix(0.0, 0L)))
        assertEquals(Verdict.ACCEPTED, f.check(fix(9.3, 1_000L)))
        // Another provider, also "precise", 20 m away at the same moment.
        assertEquals(Verdict.OTHER_PROVIDER, f.check(fix(-10.0, 1_010L, acc = 4f, provider = "fused")))
        assertEquals(Verdict.ACCEPTED, f.check(fix(18.6, 2_000L)))
    }

    @Test
    fun otherProviderTakesOverWhenGpsFallsSilent() {
        val f = FixFilter()
        assertEquals(Verdict.ACCEPTED, f.check(fix(0.0, 0L)))
        assertEquals(Verdict.ACCEPTED, f.check(fix(9.3, 1_000L)))
        assertEquals(Verdict.ACCEPTED, f.check(fix(9.3 * 5, 5_000L, acc = 4f, provider = "fused")))
    }

    @Test
    fun impossibleJumpIsDroppedButRepeatedNewPositionIsTrusted() {
        val f = FixFilter()
        assertEquals(Verdict.ACCEPTED, f.check(fix(0.0, 0L)))
        assertEquals(Verdict.ACCEPTED, f.check(fix(9.3, 1_000L)))
        // 80 m sideways in one second at 34 km/h.
        assertEquals(Verdict.IMPLAUSIBLE_JUMP, f.check(fix(18.6, 2_000L, eastM = 80.0)))
        // Back on track: accepted at once.
        assertEquals(Verdict.ACCEPTED, f.check(fix(27.9, 3_000L)))
        // If the "jumped" position keeps being reported, it is believed after a few fixes.
        var last = Verdict.IMPLAUSIBLE_JUMP
        for (i in 1..FixFilter.REANCHOR_AFTER_JUMPS + 1) {
            last = f.check(fix(27.9 + i * 9.3, 3_000L + i * 1_000L, eastM = 200.0))
        }
        assertEquals(Verdict.ACCEPTED, last)
    }

    @Test
    fun coarseFixesAreUsedWhenNoGpsIsAvailable() {
        val f = FixFilter()
        assertEquals(Verdict.ACCEPTED, f.check(fix(0.0, 0L, acc = 60f, kmh = 0.0, provider = "network")))
        assertEquals(Verdict.ACCEPTED, f.check(fix(30.0, 8_000L, acc = 45f, kmh = 0.0, provider = "network")))
    }

    @Test
    fun coarseFixesReturnAfterGpsIsLostForAWhile() {
        val f = FixFilter()
        assertEquals(Verdict.ACCEPTED, f.check(fix(0.0, 0L)))
        assertEquals(Verdict.COARSE_WHILE_PRECISE, f.check(fix(10.0, 5_000L, acc = 50f, kmh = 0.0, provider = "network")))
        // Tunnel: no GPS for longer than PRECISE_FRESH_MS.
        val later = FixFilter.PRECISE_FRESH_MS + 1_000L
        assertEquals(Verdict.ACCEPTED, f.check(fix(150.0, later, acc = 50f, kmh = 0.0, provider = "network")))
    }

    @Test
    fun fastCarWithoutReportedSpeedIsNotMistakenForJumps() {
        val f = FixFilter()
        var accepted = 0
        for (i in 0..20) {
            if (f.accept(fix(i * 33.3, 1_000L * i, acc = 3f, kmh = 0.0))) accepted++
        }
        // At most the re-anchoring steps right after the start are lost.
        assertTrue("accepted $accepted of 21", accepted >= 21 - FixFilter.REANCHOR_AFTER_JUMPS)
    }

    @Test
    fun staleUselessAndOlderFixesAreDropped() {
        val f = FixFilter()
        assertEquals(Verdict.TOO_COARSE, f.check(fix(0.0, 0L, acc = 999f)))
        assertEquals(Verdict.TOO_COARSE, f.check(fix(0.0, 0L, acc = Float.NaN)))
        assertEquals(Verdict.ACCEPTED, f.check(fix(0.0, 5_000L)))
        assertEquals(Verdict.STALE, f.check(fix(1.0, 5_000L)))
        assertEquals(Verdict.STALE, f.check(fix(1.0, 4_000L)))
    }

    @Test
    fun afterLongPauseAnyPositionIsAccepted() {
        val f = FixFilter()
        assertEquals(Verdict.ACCEPTED, f.check(fix(0.0, 0L)))
        assertEquals(Verdict.ACCEPTED, f.check(fix(2_000.0, FixFilter.REANCHOR_GAP_MS + 1L, kmh = 0.0)))
    }
}

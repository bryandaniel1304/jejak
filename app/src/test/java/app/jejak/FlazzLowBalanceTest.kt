package app.jejak

import app.jejak.data.FlazzLowBalance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlazzLowBalanceTest {

    /** Runs balances through the rule like the service does; returns at which balances it warned. */
    private fun warnings(balances: List<Long>, hasLedger: Boolean = true): List<Long> {
        var warned = false
        val out = mutableListOf<Long>()
        balances.forEach { b ->
            val (warn, next) = FlazzLowBalance.step(hasLedger, b, warned)
            if (warn) out += b
            warned = next
        }
        return out
    }

    @Test
    fun limitIsFiftyThousandExclusive() {
        assertFalse(FlazzLowBalance.isLow(50_000L))
        assertTrue(FlazzLowBalance.isLow(49_999L))
        assertTrue(FlazzLowBalance.isLow(-8_500L))
    }

    @Test
    fun warnsOnceWhenDroppingBelowAndAgainAfterTopUp() {
        // 153k → tolls → 44.5k (warn) → 36k, 27.5k (quiet) → top up 127.5k → 42.5k (warn again).
        val seen = warnings(listOf(153_000L, 61_000L, 44_500L, 36_000L, 27_500L, 127_500L, 42_500L))
        assertEquals(listOf(44_500L, 42_500L), seen)
    }

    @Test
    fun emptyLedgerNeverWarns() {
        assertEquals(emptyList<Long>(), warnings(listOf(0L, 0L), hasLedger = false))
    }

    @Test
    fun alreadyWarnedSurvivesRestart() {
        // After a restart the stored flag is true: a low balance stays quiet.
        val (warn, warned) = FlazzLowBalance.step(true, 30_000L, warned = true)
        assertFalse(warn)
        assertTrue(warned)
    }
}

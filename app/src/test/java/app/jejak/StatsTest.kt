package app.jejak

import app.jejak.data.Expense
import app.jejak.data.FlazzTx
import app.jejak.data.KIND_SPEND
import app.jejak.data.KIND_TOPUP
import app.jejak.data.Trip
import app.jejak.data.dailyStats
import app.jejak.data.expenseByCategory
import app.jejak.data.expenseTotal
import app.jejak.data.flazzBalance
import app.jejak.data.fuelByCategory
import app.jejak.data.fuelTotal
import app.jejak.data.tripCost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsTest {

    private fun expense(amount: Long, cat: String, t: Long, tripId: String? = null) =
        Expense(id = "e$t", timeMs = t, amountRp = amount, category = cat, tripId = tripId)

    private fun trip(id: String, start: Long, distance: Double) =
        Trip(id = id, startedAt = start, endedAt = start + 600_000L, distanceM = distance)

    @Test
    fun flazzBalanceIsTopUpsMinusSpends() {
        val txs = listOf(
            FlazzTx(id = "1", timeMs = 1, kind = KIND_TOPUP, amountRp = 100_000),
            FlazzTx(id = "2", timeMs = 2, kind = KIND_SPEND, amountRp = 12_000),
            FlazzTx(id = "3", timeMs = 3, kind = KIND_SPEND, amountRp = 8_000),
        )
        assertEquals(80_000L, flazzBalance(txs))
    }

    @Test
    fun expenseTotalsRespectRange() {
        val list = listOf(
            expense(10_000, "BBM", 100),
            expense(5_000, "Tol", 200),
            expense(7_000, "Makan", 300),
        )
        assertEquals(15_000L, expenseTotal(list, 0, 300))
        assertEquals(5_000L, expenseTotal(list, 150, 250))
    }

    @Test
    fun categoryTotalsSortedDescending() {
        val list = listOf(
            expense(10_000, "BBM", 100),
            expense(5_000, "Tol", 200),
            expense(7_000, "BBM", 300),
        )
        val cats = expenseByCategory(list, 0, Long.MAX_VALUE)
        assertEquals("BBM" to 17_000L, cats[0])
        assertEquals("Tol" to 5_000L, cats[1])
    }

    @Test
    fun tripCostOnlyCountsLinkedExpenses() {
        val list = listOf(
            expense(10_000, "BBM", 100, tripId = "t1"),
            expense(5_000, "Tol", 200, tripId = "t2"),
            expense(3_000, "Parkir", 300, tripId = "t1"),
        )
        assertEquals(13_000L, tripCost(list, "t1"))
    }

    @Test
    fun fuelSpendingIgnoresFlazzMirrors() {
        val list = listOf(
            expense(50_000, "Pertamax", 100),
            Expense(id = "flazz", timeMs = 200, amountRp = 15_000, category = "Flazz", fromFlazz = true),
            expense(20_000, "Pertalite", 300),
        )
        assertEquals(70_000L, fuelTotal(list, 0, Long.MAX_VALUE))
        assertEquals(50_000L, fuelTotal(list, 0, 200))
        val cats = fuelByCategory(list, 0, Long.MAX_VALUE)
        assertEquals("Pertamax" to 50_000L, cats[0])
        assertEquals("Pertalite" to 20_000L, cats[1])
        assertEquals(2, cats.size)
    }

    @Test
    fun dailyStatsCoversSevenDaysEndingToday() {
        val now = System.currentTimeMillis()
        val trips = listOf(trip("a", now - 1_000L, 4_000.0))
        val stats = dailyStats(trips, emptyList(), now, days = 7)
        assertEquals(7, stats.size)
        assertEquals(4_000.0, stats.last().distanceM, 0.01)
        assertEquals(1, stats.last().tripCount)
        assertTrue(stats.dropLast(1).all { it.distanceM == 0.0 })
    }
}

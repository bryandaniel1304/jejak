package app.jejak.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val jakartaZone: ZoneId = ZoneId.of("Asia/Jakarta")

/** Current Flazz balance from the recorded ledger: top-ups minus spends. */
fun flazzBalance(list: List<FlazzTx>): Long =
    list.sumOf { if (it.isTopUp) it.amountRp else -it.amountRp }

/** Total expenses with timeMs in [fromMs, toMs). */
fun expenseTotal(list: List<Expense>, fromMs: Long, toMs: Long): Long =
    list.filter { it.timeMs in fromMs until toMs }.sumOf { it.amountRp }

/** Spending per category in [fromMs, toMs), largest first. */
fun expenseByCategory(list: List<Expense>, fromMs: Long, toMs: Long): List<Pair<String, Long>> =
    list.filter { it.timeMs in fromMs until toMs }
        .groupBy { it.category }
        .map { (cat, items) -> cat to items.sumOf { it.amountRp } }
        .sortedByDescending { it.second }

/** Fuel (bensin) spending in [fromMs, toMs): manual fuel entries only, never Flazz mirrors. */
fun fuelTotal(list: List<Expense>, fromMs: Long, toMs: Long): Long =
    list.filter { !it.fromFlazz && it.timeMs in fromMs until toMs }.sumOf { it.amountRp }

/** Fuel spending per fuel type in [fromMs, toMs), largest first. */
fun fuelByCategory(list: List<Expense>, fromMs: Long, toMs: Long): List<Pair<String, Long>> =
    list.filter { !it.fromFlazz && it.timeMs in fromMs until toMs }
        .groupBy { it.category }
        .map { (cat, items) -> cat to items.sumOf { it.amountRp } }
        .sortedByDescending { it.second }

/** Total Flazz spends in range. */
fun flazzSpentTotal(list: List<FlazzTx>, fromMs: Long, toMs: Long): Long =
    list.filter { !it.isTopUp && it.timeMs in fromMs until toMs }.sumOf { it.amountRp }

fun flazzTopUpTotal(list: List<FlazzTx>, fromMs: Long, toMs: Long): Long =
    list.filter { it.isTopUp && it.timeMs in fromMs until toMs }.sumOf { it.amountRp }

/** Cost attributed to a trip: every expense linked to it (Flazz spends are mirrored there). */
fun tripCost(expenses: List<Expense>, tripId: String): Long =
    expenses.filter { it.tripId == tripId }.sumOf { it.amountRp }

data class DayStat(
    val date: LocalDate,
    val distanceM: Double,
    val tripCount: Int,
    val spendRp: Long,
)

/** Last [days] days ending at [now]'s date in WIB, oldest first. */
fun dailyStats(trips: List<Trip>, expenses: List<Expense>, now: Long, days: Int = 7): List<DayStat> {
    val today = Instant.ofEpochMilli(now).atZone(jakartaZone).toLocalDate()
    val start = today.minusDays((days - 1).toLong())
    val tripByDay = trips.groupBy { Instant.ofEpochMilli(it.startedAt).atZone(jakartaZone).toLocalDate() }
    val spendByDay = expenses.groupBy { Instant.ofEpochMilli(it.timeMs).atZone(jakartaZone).toLocalDate() }
    return (0 until days).map { i ->
        val d = start.plusDays(i.toLong())
        val t = tripByDay[d].orEmpty()
        DayStat(
            date = d,
            distanceM = t.sumOf { it.distanceM },
            tripCount = t.size,
            spendRp = spendByDay[d].orEmpty().sumOf { it.amountRp },
        )
    }
}

/** Weekly moving average trip distance: null when not enough data. */
fun totalDistanceM(trips: List<Trip>): Double = trips.sumOf { it.distanceM }

/** Short Indonesian day label: "Sen", "Sel", … */
fun dayShortLabel(date: LocalDate): String = when (date.dayOfWeek.value) {
    1 -> "Sen"
    2 -> "Sel"
    3 -> "Rab"
    4 -> "Kam"
    5 -> "Jum"
    6 -> "Sab"
    else -> "Min"
}

/** Fuel + Flazz cost linked to trips having [tag] (empty tag → all tagged trips excluded? empty = all trips). */
fun reimburseTotal(expenses: List<Expense>, trips: List<Trip>, tag: String): Long {
    val ids = trips.filter { tag.isBlank() || it.tag.equals(tag, ignoreCase = true) }.map { it.id }.toSet()
    return expenses.filter { it.tripId != null && it.tripId in ids }.sumOf { it.amountRp }
}

/**
 * Low Flazz balance warning: once when the app's ledger balance drops below [LIMIT_RP], and
 * again only after a top-up has lifted it back to the limit or above.
 */
object FlazzLowBalance {
    const val LIMIT_RP = 50_000L

    fun isLow(balanceRp: Long): Boolean = balanceRp < LIMIT_RP

    /**
     * For a new balance, whether to warn now and the "already warned" state to keep.
     * An empty ledger (Flazz not used in Jejak yet) never warns.
     */
    fun step(hasLedger: Boolean, balanceRp: Long, warned: Boolean): Pair<Boolean, Boolean> = when {
        !hasLedger -> false to warned
        !isLow(balanceRp) -> false to false
        warned -> false to true
        else -> true to true
    }
}

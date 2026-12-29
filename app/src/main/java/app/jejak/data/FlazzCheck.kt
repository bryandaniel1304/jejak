package app.jejak.data

import kotlin.math.abs

/**
 * Regular balance check: the user reads the real balance from the card. Tolls missed since the last
 * check are booked first; whatever is still missing after that was parking nobody wrote down.
 */
object FlazzCheck {
    const val ID_PREFIX = "cek-"
    private const val SAME_TAP_MS = 5L * 60_000L

    /** Entries before this moment are settled: the last check, else the card's first top-up. */
    fun settledUntil(ledger: List<FlazzTx>): Long =
        ledger.filter { it.id.startsWith(ID_PREFIX) }.maxOfOrNull { it.timeMs }
            ?: ledger.filter { it.isTopUp }.minOfOrNull { it.timeMs }
            ?: Long.MAX_VALUE

    /**
     * Paid gates on [trips] (all of this card's car) that the [ledger] lacks. A tap is matched by trip,
     * time and amount, since twin gates have different ids. [bookedIds] also holds tolls the user deleted.
     */
    fun missingTolls(ledger: List<FlazzTx>, trips: List<Trip>, bookedIds: Set<String>): List<TollCharge> {
        val since = settledUntil(ledger)
        val tolls = ledger.filter { !it.isTopUp && it.category == TollLedger.CATEGORY }
        return trips.filter { t -> (t.points.lastOrNull()?.t ?: 0L) > since }
            .flatMap { TollMeter.replay(it.id, it.points) }
            .filter { c ->
                c.amountRp > 0L && c.timeMs > since && c.id !in bookedIds &&
                    tolls.none { it.tripId == c.tripId && it.amountRp == c.amountRp && abs(it.timeMs - c.timeMs) < SAME_TAP_MS }
            }
            .sortedBy { it.timeMs }
    }

    /** Reminder: Sunday 19:00 WIB strictly after [now]. */
    fun nextReminder(now: Long): Long {
        val zone = java.time.ZoneId.of("Asia/Jakarta")
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val sunday = today.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SUNDAY))
        fun at(date: java.time.LocalDate) = date.atTime(19, 0).atZone(zone).toInstant().toEpochMilli()
        return at(sunday).takeIf { it > now } ?: at(sunday.plusWeeks(1))
    }

    /** Cards in use that were not checked in the last two days, so an early weekend check is not nagged about. */
    fun dueCards(cards: List<FlazzCard>, ledgers: Map<String, List<FlazzTx>>, now: Long): List<FlazzCard> =
        cards.filter { card ->
            card.hasBalance && ledgers[card.carId].orEmpty().none { it.id.startsWith(ID_PREFIX) && now - it.timeMs < 2 * 86_400_000L }
        }

    /** What is left to explain: above 0 is unrecorded parking, below 0 is money Jejak did not know about. */
    fun gap(balanceRp: Long, missedTollRp: Long, topUpRp: Long, actualRp: Long): Long =
        balanceRp - missedTollRp + topUpRp - actualRp

    /** The entry that closes the check, so the balance ends at what the card shows. */
    fun closingTx(gapRp: Long, carId: String, nowMs: Long): FlazzTx = FlazzTx(
        id = "$ID_PREFIX$nowMs",
        timeMs = nowMs,
        kind = if (gapRp < 0L) KIND_TOPUP else KIND_SPEND,
        amountRp = abs(gapRp),
        category = if (gapRp < 0L) "" else Parking.CATEGORY,
        note = when {
            gapRp > 0L -> "Parkir · selisih cek saldo"
            gapRp < 0L -> "Cek saldo · top up belum tercatat"
            else -> "Cek saldo · cocok"
        },
        expenseId = if (gapRp > 0L) "exp-$ID_PREFIX$nowMs" else null,
        vehicleId = carId,
    )
}

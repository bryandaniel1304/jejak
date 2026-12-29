package app.jejak.data

/** The Flazz card kept in one car, with its own ledger and balance. */
data class FlazzCard(
    val carId: String,
    val label: String,
    val balanceRp: Long,
    /** Without a recorded top-up the balance is unknown: only taps have been counted. */
    val hasBalance: Boolean,
    /** The garage has several cars, so the car is named wherever this card is mentioned. */
    val named: Boolean,
) {
    /** "Mobil A · saldo Rp 10.000", for notices. */
    val text: String
        get() = (if (named) "$label · " else "") +
            if (hasBalance) "saldo ${formatRp(balanceRp)}" else "saldo awal belum diisi"
}

/** Splits the one Flazz ledger into a card per car. */
object FlazzCards {
    fun carId(vehicleId: String): String = vehicleId.ifBlank { DEFAULT_CAR_ID }

    /** Entries without a car (recorded before cards were split) follow their trip, else the first car. */
    private fun cardOf(tx: FlazzTx, tripCars: Map<String, String>, fallback: String): String =
        tx.vehicleId.ifBlank { tx.tripId?.let { tripCars[it] }.orEmpty() }.ifBlank { fallback }

    private fun fallbackCar(profiles: List<CarProfile>): String {
        val ids = profiles.map { carId(it.id) }
        return if (ids.isEmpty() || DEFAULT_CAR_ID in ids) DEFAULT_CAR_ID else ids.first()
    }

    /** Ledger entries per car id. */
    fun ledgers(flazz: List<FlazzTx>, trips: List<Trip>, profiles: List<CarProfile>): Map<String, List<FlazzTx>> {
        val tripCars = trips.associate { it.id to it.vehicleId }
        val fallback = fallbackCar(profiles)
        return flazz.groupBy { cardOf(it, tripCars, fallback) }
    }

    /** One card per car, in garage order. */
    fun all(flazz: List<FlazzTx>, trips: List<Trip>, profiles: List<CarProfile>): List<FlazzCard> {
        val ledgers = ledgers(flazz, trips, profiles)
        return profiles.map { p ->
            val txs = ledgers[carId(p.id)].orEmpty()
            FlazzCard(
                carId = carId(p.id),
                label = p.label,
                balanceRp = flazzBalance(txs),
                hasBalance = txs.any { it.isTopUp },
                named = profiles.size > 1,
            )
        }
    }

    /**
     * Top-up to record so that a card without one ends at [actualBalanceRp], the balance the user
     * read from the card now: taps already counted were paid before that reading.
     */
    fun openingTopUp(card: FlazzCard, actualBalanceRp: Long): Long = actualBalanceRp - card.balanceRp
}

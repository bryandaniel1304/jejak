package app.jejak.data

import kotlinx.serialization.Serializable

/** A parking place with the tariff the user entered for it; parking there is charged by the hour. */
@Serializable
data class ParkingPlace(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val firstHourRp: Long = 0L,
    val nextHourRp: Long = 0L,
    /** Highest charge per 24 hours (0 = no cap). */
    val maxPerDayRp: Long = 0L,
    /** A stay no longer than this costs nothing. */
    val freeMinutes: Int = 0,
    /** No parking fee here (home, office). */
    val free: Boolean = false,
) {
    /** One price per entry, whatever the length of the stay. */
    val isFlat: Boolean get() = isPaid && nextHourRp == 0L
    val isPaid: Boolean get() = !free && firstHourRp > 0L
}

/** The car stood still between two recorded trips. */
data class ParkingStay(
    val id: String,
    val previousTripId: String,
    val lat: Double,
    val lon: Double,
    val fromMs: Long,
    val toMs: Long,
    val placeName: String?,
    val vehicleId: String = "",
    /** False when the drive away was not recorded: the car left somewhere between [fromMs] and [toMs]. */
    val exitKnown: Boolean = true,
) {
    val durationMs: Long get() = toMs - fromMs
    /** The same stay once the user has said how many hours it lasted. */
    fun lasting(hours: Int): ParkingStay = copy(toMs = fromMs + hours * 3_600_000L, exitKnown = true)

    val lengthText: String get() = if (exitKnown) formatDuration(durationMs) else "jam keluar tidak terekam"
}

/** A parking stay that has just been charged. */
data class ParkingEvent(val stay: ParkingStay, val name: String, val amountRp: Long, val cardText: String)

/** Pure parking rules: stays come from the recorded trips, fees from the user's tariffs. */
object Parking {
    const val CATEGORY = "Parkir"
    const val MIN_STAY_MS = 5 * 60_000L
    /** The next trip must start this close to where the last one ended, or a drive went unrecorded. */
    const val SAME_SPOT_M = 250.0
    /** A saved tariff applies this far around the spot it was set at. */
    const val PLACE_RADIUS_M = 150.0
    private const val HOUR_MS = 3_600_000L

    fun stayBetween(prev: Trip, nextFirst: TrackPoint, nextStartName: String?, nextVehicleId: String = prev.vehicleId, places: List<ParkingPlace> = emptyList()): ParkingStay? {
        // Leaving in another car says nothing about when this one left.
        if (FlazzCards.carId(prev.vehicleId) != FlazzCards.carId(nextVehicleId)) return null
        val end = prev.points.lastOrNull() ?: return null
        if (nextFirst.t - end.t < MIN_STAY_MS) return null
        val sameSpot = haversineM(LatLon(end.lat, end.lon), LatLon(nextFirst.lat, nextFirst.lon)) <= SAME_SPOT_M
        // A short drive away can go unrecorded. A flat fee is owed all the same; for an hourly one the user
        // is asked how long it was.
        if (!sameSpot && placeAt(places, end.lat, end.lon)?.isPaid != true) return null
        return ParkingStay(
            id = "park-${prev.id}",
            previousTripId = prev.id,
            lat = end.lat,
            lon = end.lon,
            fromMs = end.t,
            toMs = nextFirst.t,
            placeName = (if (sameSpot) nextStartName ?: prev.endName else prev.endName)?.takeIf { it.isNotBlank() },
            vehicleId = FlazzCards.carId(prev.vehicleId),
            exitKnown = sameSpot,
        )
    }

    /** Finished stays, newest first. */
    fun stays(trips: List<Trip>, active: ActiveTrip?, limit: Int, places: List<ParkingPlace> = emptyList()): List<ParkingStay> {
        val sorted = trips.filter { it.points.isNotEmpty() }.sortedByDescending { it.points.first().t }
        val out = mutableListOf<ParkingStay>()
        val firstActive = active?.points?.firstOrNull()
        if (firstActive != null) sorted.firstOrNull()?.let { p -> stayBetween(p, firstActive, active.startName, active.vehicleId, places)?.let(out::add) }
        for (i in 0 until sorted.size - 1) {
            if (out.size >= limit) break
            stayBetween(sorted[i + 1], sorted[i].points.first(), sorted[i].startName, sorted[i].vehicleId, places)?.let(out::add)
        }
        return out.take(limit)
    }

    /** The saved place nearest to the spot, within [PLACE_RADIUS_M]. */
    fun placeAt(places: List<ParkingPlace>, lat: Double, lon: Double): ParkingPlace? =
        places.map { it to haversineM(LatLon(it.lat, it.lon), LatLon(lat, lon)) }
            .filter { it.second <= PLACE_RADIUS_M }
            .minByOrNull { it.second }?.first

    fun fee(place: ParkingPlace, stay: ParkingStay): Long = when {
        stay.exitKnown -> fee(place, stay.durationMs)
        place.isFlat -> place.firstHourRp
        else -> 0L
    }

    /** When the fee was paid: on leaving, or on arrival when the exit was not recorded. */
    private fun paidAt(stay: ParkingStay): Long = if (stay.exitKnown) stay.toMs else stay.fromMs

    /** Every started hour counts; the daily cap applies per started 24 hours. */
    fun fee(place: ParkingPlace, durationMs: Long): Long {
        if (place.free || durationMs <= 0L || durationMs <= place.freeMinutes * 60_000L) return 0L
        fun hourly(hours: Long): Long = if (hours <= 0L) 0L else place.firstHourRp + (hours - 1) * place.nextHourRp
        val hours = (durationMs + HOUR_MS - 1) / HOUR_MS
        if (place.maxPerDayRp <= 0L) return hourly(hours)
        val days = hours / 24
        val restHours = hours % 24
        val rest = if (days > 0) restHours * place.nextHourRp else hourly(restHours)
        return days * minOf(place.maxPerDayRp, hourly(24)) + minOf(place.maxPerDayRp, rest)
    }

    fun flazzTx(stay: ParkingStay, name: String, amountRp: Long): FlazzTx = FlazzTx(
        id = stay.id,
        timeMs = paidAt(stay),
        kind = KIND_SPEND,
        amountRp = amountRp,
        category = CATEGORY,
        note = label(stay, name),
        tripId = stay.previousTripId,
        expenseId = "exp-${stay.id}",
    )

    fun expense(stay: ParkingStay, name: String, amountRp: Long): Expense = Expense(
        id = "exp-${stay.id}",
        timeMs = paidAt(stay),
        amountRp = amountRp,
        category = "Flazz",
        note = "Flazz · $CATEGORY — ${label(stay, name)}",
        tripId = stay.previousTripId,
        fromFlazz = true,
    )

    private fun label(stay: ParkingStay, name: String) = "Parkir $name · ${stay.lengthText}"
}

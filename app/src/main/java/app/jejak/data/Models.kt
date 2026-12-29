package app.jejak.data

import kotlinx.serialization.Serializable

/**
 * One real GPS fix taken while recording. [speedKmh] is the device-reported
 * speed when available, otherwise derived from consecutive fixes.
 */
@Serializable
data class TrackPoint(
    val lat: Double,
    val lon: Double,
    val t: Long,
    val speedKmh: Double = 0.0,
    val accuracyM: Float = 0f,
)

/** A finished, persisted journey. */
@Serializable
data class Trip(
    val id: String,
    val startedAt: Long,
    val endedAt: Long = 0L,
    val points: List<TrackPoint> = emptyList(),
    val distanceM: Double = 0.0,
    val maxSpeedKmh: Double = 0.0,
    val avgSpeedKmh: Double = 0.0,
    val startName: String? = null,
    val endName: String? = null,
    val destinationName: String? = null,
    val note: String = "",
    /** User tag such as Kerja / Pribadi / Komuter for filtering reports & reimbursement. */
    val tag: String = "",
    /** Relative filename of the receipt photo stored in app-private filesDir/receipts. */
    val receiptFile: String? = null,
    /** Car profile driven on this trip ("" = default/legacy vehicle). */
    val vehicleId: String = "",
) {
    val isFinished: Boolean get() = endedAt > 0L
    val durationMs: Long get() = if (endedAt > 0L) (endedAt - startedAt).coerceAtLeast(0L) else 0L
    val path: List<LatLon> get() = points.map { LatLon(it.lat, it.lon) }
}

/**
 * In-progress trip. Persisted as a checkpoint so a service restart or app
 * reopening never loses the journey being recorded.
 */
@Serializable
data class ActiveTrip(
    val id: String,
    val startedAt: Long,
    val points: List<TrackPoint> = emptyList(),
    val distanceM: Double = 0.0,
    val maxSpeedKmh: Double = 0.0,
    val currentSpeedKmh: Double = 0.0,
    val avgSpeedKmh: Double = 0.0,
    val lastAccuracyM: Float = 0f,
    val startName: String? = null,
    val destinationName: String? = null,
    val startedAtLabel: String = "",
    /** Car profile that was active when the trip started. */
    val vehicleId: String = "",
) {
    val lastPoint: TrackPoint? get() = points.lastOrNull()
}

/** A manual expense entry. [fromFlazz] marks entries mirrored from the Flazz ledger. */
@Serializable
data class Expense(
    val id: String,
    val timeMs: Long,
    val amountRp: Long,
    val category: String,
    val note: String = "",
    val tripId: String? = null,
    val fromFlazz: Boolean = false,
    /** Real liters filled at the pump (0 = not recorded; excluded from fuel consumption analysis). */
    val liters: Double = 0.0,
    /** Optional odometer reading in km at fill-up (0 = not recorded). */
    val odometerKm: Double = 0.0,
    /** Which car profile this fuel fill belongs to ("" = default/legacy vehicle). */
    val vehicleId: String = "",
    /** Energy delivered by the charger in kWh, for an electric car (0 = not recorded). */
    val kwh: Double = 0.0,
    /** Battery level before / after charging in percent (-1 = not recorded). */
    val batteryStartPct: Int = -1,
    val batteryEndPct: Int = -1,
) {
    /** A charging session of an electric car rather than a fuel fill. */
    val isCharge: Boolean get() = kwh > 0.0 || batteryEndPct >= 0 || category in CHARGE_TYPES
}

/** Car profile used by the adaptive fuel / electricity consumption analysis. */
@Serializable
data class CarProfile(
    val id: String = "",
    val name: String = "",
    val carType: String = "",
    val year: Int = 0,
    /** [POWERTRAIN_FUEL] for a petrol/diesel car, [POWERTRAIN_ELECTRIC] for a battery-electric car. */
    val powertrain: String = POWERTRAIN_FUEL,
    val fuelType: String = "Pertalite",
    val transmission: String = "Otomatis",
    val engineCc: Int = 0,
    /** Manufacturer / initial reference consumption in km per liter. */
    val baselineKmPerLiter: Double = 0.0,
    val tankCapacityL: Double = 0.0,
    /** Average toll tariff per km (Rp/km) entered by the user for toll-cost estimates. */
    val tollRatePerKmRp: Long = 0L,
    val updatedAt: Long = 0L,
    /** Usable battery capacity in kWh (electric cars, optional). */
    val batteryKwh: Double = 0.0,
    /** Manufacturer / initial reference consumption in km per kWh (electric cars). */
    val baselineKmPerKwh: Double = 0.0,
    /** The car's own Bluetooth (head unit): when the phone connects to it, this car is selected. */
    val bluetoothName: String = "",
    val bluetoothAddress: String = "",
) {
    val isElectric: Boolean get() = powertrain == POWERTRAIN_ELECTRIC

    val isComplete: Boolean
        get() = carType.isNotBlank() && (if (isElectric) baselineKmPerKwh > 0.0 else baselineKmPerLiter > 0.0)

    /** Short name for chips and lists. */
    val label: String get() = name.ifBlank { carType.ifBlank { "Kendaraan" } }
}

const val POWERTRAIN_FUEL = "BENSIN"
const val POWERTRAIN_ELECTRIC = "LISTRIK"

/** Picks the car from the Bluetooth devices the phone is connected to (Profil → Bluetooth mobil). */
object CarBluetoothPolicy {
    /** A Bluetooth connection that comes late still moves a trip that started at most this long ago. */
    const val RETAG_WINDOW_MS = 15 * 60_000L

    /** The car whose linked Bluetooth device is among [connectedAddresses], if any. */
    fun carFor(profiles: List<CarProfile>, connectedAddresses: Collection<String>): CarProfile? =
        profiles.firstOrNull { p ->
            p.bluetoothAddress.isNotBlank() && connectedAddresses.any { it.equals(p.bluetoothAddress, ignoreCase = true) }
        }

    /** Whether the running trip should be moved to [vehicleId]: it is another car and the trip has only just begun. */
    fun shouldRetag(active: ActiveTrip?, vehicleId: String, nowMs: Long): Boolean =
        active != null && active.vehicleId != vehicleId && nowMs - active.startedAt in 0..RETAG_WINDOW_MS
}

/** True when [vehicleId] (as stored on a trip or expense) belongs to [profile]; "" means the default car. */
fun CarProfile.owns(vehicleId: String): Boolean =
    vehicleId == id || (vehicleId.isBlank() && (id.isBlank() || id == DEFAULT_CAR_ID))

val TRANSMISSIONS = listOf("Otomatis", "CVT", "Manual")

/** Journey tags for reports & reimbursement. */
val TRIP_TAGS = listOf("Kerja", "Pribadi", "Komuter")

const val DEFAULT_CAR_ID = "car-default"

/** A Flazz card event: top-up or spend. Balance = sum(TOPUP) - sum(SPEND). */
@Serializable
data class FlazzTx(
    val id: String,
    val timeMs: Long,
    val kind: String,
    val amountRp: Long,
    val category: String = "",
    val note: String = "",
    val tripId: String? = null,
    val expenseId: String? = null,
    /** Car whose card was used ("" = recorded before cards were split, see [FlazzCards]). */
    val vehicleId: String = "",
) {
    val isTopUp: Boolean get() = kind == KIND_TOPUP
}

const val KIND_TOPUP = "TOPUP"
const val KIND_SPEND = "SPEND"

/** Scheduled "waktunya berangkat" reminder for a destination. */
@Serializable
data class DepartureReminder(
    val id: String,
    val destName: String,
    val destDetail: String = "",
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val departAtMs: Long,
    val arriveAtMs: Long,
    val travelDurationS: Double = 0.0,
    val bufferMin: Int = 0,
    val createdAt: Long = 0L,
)

/** Saved favourite destination (Rumah, Kantor, SPBU langganan, …) for one-tap routing. */
@Serializable
data class FavoritePlace(
    val id: String,
    val name: String,
    val address: String = "",
    val lat: Double,
    val lon: Double,
    val createdAt: Long = 0L,
)

/** One real NFC scan of the Flazz card recorded automatically with its date/time. */
@Serializable
data class FlazzScan(
    val id: String,
    val timeMs: Long,
    val uid: String,
    val source: String = "nfc",
)

/** Plain live fix for the location dot (not persisted). */
data class LocationFix(
    val lat: Double,
    val lon: Double,
    val accuracyM: Float,
    val timeMs: Long,
) {
    val point: LatLon get() = LatLon(lat, lon)
}

/** Fuel types used by the Bensin ledger (expenses only track fuel; Flazz has its own ledger). */
val FUEL_TYPES = listOf("Pertalite", "Pertamax", "Pertamax Turbo", "Solar", "Dexlite", "Lainnya")

/** Where an electric car was charged, used as the category of a charging entry. */
val CHARGE_TYPES = listOf("Charging rumah", "SPKLU", "Listrik lainnya")
val FLAZZ_SPEND_CATEGORIES = listOf("Tol", "Parkir", "Transit", "Makan", "Belanja", "Lainnya")

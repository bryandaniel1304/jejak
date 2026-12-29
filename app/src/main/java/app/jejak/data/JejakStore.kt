package app.jejak.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Single source of truth for everything Jejak records, persisted as plain JSON
 * files in app-private storage. No cloud, no account — the journal stays on
 * this phone.
 */
class JejakStore(context: Context) {

    private val appContext = context.applicationContext
    private val dir: File = appContext.filesDir
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ioMutex = Mutex()

    private fun ctxPrefs() = appContext.getSharedPreferences("jejak_prefs", Context.MODE_PRIVATE)

    private val _trips = MutableStateFlow<List<Trip>>(emptyList())
    val trips: StateFlow<List<Trip>> = _trips.asStateFlow()

    private val _active = MutableStateFlow<ActiveTrip?>(null)
    val active: StateFlow<ActiveTrip?> = _active.asStateFlow()

    private val _expenses = MutableStateFlow<List<Expense>>(emptyList())
    val expenses: StateFlow<List<Expense>> = _expenses.asStateFlow()

    private val _flazz = MutableStateFlow<List<FlazzTx>>(emptyList())
    val flazz: StateFlow<List<FlazzTx>> = _flazz.asStateFlow()

    private val _profile = MutableStateFlow(CarProfile(id = DEFAULT_CAR_ID))
    val profile: StateFlow<CarProfile> = _profile.asStateFlow()

    private val _profiles = MutableStateFlow<List<CarProfile>>(emptyList())
    val profiles: StateFlow<List<CarProfile>> = _profiles.asStateFlow()

    private val _scans = MutableStateFlow<List<FlazzScan>>(emptyList())
    val flazzScans: StateFlow<List<FlazzScan>> = _scans.asStateFlow()

    private val _favorites = MutableStateFlow<List<FavoritePlace>>(emptyList())
    val favorites: StateFlow<List<FavoritePlace>> = _favorites.asStateFlow()

    private val _parkingPlaces = MutableStateFlow<List<ParkingPlace>>(emptyList())
    /** Places with a parking tariff entered by the user. */
    val parkingPlaces: StateFlow<List<ParkingPlace>> = _parkingPlaces.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _tollEvents = MutableSharedFlow<TollEvent>(extraBufferCapacity = 16)
    /** Flazz deductions made by the gate meter, for the toast and the silent notification. */
    val tollEvents: SharedFlow<TollEvent> = _tollEvents.asSharedFlow()

    private val tollLock = Any()
    private var tollMeter: TollMeter? = null

    init {
        scope.launch {
            ioMutex.withLock {
                _trips.value = readList<Trip>("trips.json").sortedByDescending { it.startedAt }
                _expenses.value = readList<Expense>("expenses.json").sortedByDescending { it.timeMs }
                _flazz.value = readList<FlazzTx>("flazz.json").sortedByDescending { it.timeMs }
                val savedProfiles = readList<CarProfile>("car_profiles.json")
                val legacy = runCatching {
                    File(dir, "car_profile.json").takeIf { it.exists() }?.readText()?.let {
                        json.decodeFromString<CarProfile>(it)
                    }
                }.getOrNull()
                val profiles = when {
                    savedProfiles.isNotEmpty() -> savedProfiles
                    legacy != null -> listOf(legacy.copy(id = legacy.id.ifBlank { DEFAULT_CAR_ID }))
                    else -> listOf(CarProfile(id = DEFAULT_CAR_ID))
                }
                val activeId = ctxPrefs().getString("active_vehicle_id", null)
                _profiles.value = profiles
                _profile.value = profiles.firstOrNull { it.id == activeId } ?: profiles.first()
                _scans.value = readList<FlazzScan>("flazz_scans.json").sortedByDescending { it.timeMs }
                _favorites.value = readList<FavoritePlace>("favorites.json").sortedByDescending { it.createdAt }
                _parkingPlaces.value = readList("parking_places.json")
                _active.value = runCatching {
                    File(dir, "active.json").takeIf { it.exists() }?.readText()?.let {
                        json.decodeFromString<ActiveTrip>(it)
                    }
                }.getOrNull()
            }
            _loaded.value = true
        }
    }

    // ---------------------------------------------------------------- active trip

    fun startActive(id: String, startedAt: Long, destinationName: String?, startedAtLabel: String) {
        val next = ActiveTrip(
            id = id,
            startedAt = startedAt,
            destinationName = destinationName?.takeIf { it.isNotBlank() },
            startedAtLabel = startedAtLabel,
            vehicleId = _profile.value.id.ifBlank { DEFAULT_CAR_ID },
        )
        _active.value = next
        persist("active.json", json.encodeToString(next))
    }

    fun setActiveStartName(name: String?) {
        val cur = _active.value ?: return
        if (name.isNullOrBlank() || cur.startName == name) return
        val next = cur.copy(startName = name)
        _active.value = next
        persist("active.json", json.encodeToString(next))
    }

    fun setActiveDestination(destinationName: String?) {
        val cur = _active.value ?: return
        val next = cur.copy(destinationName = destinationName?.takeIf { it.isNotBlank() })
        if (next == cur) return
        _active.value = next
        persist("active.json", json.encodeToString(next))
    }

    /** Live ingest from the recorder service. Persists whenever a point is appended. */
    fun ingest(point: TrackPoint) {
        val cur = _active.value ?: return
        val next = TripRecorder.ingest(cur, point)
        if (next === cur) return
        _active.value = next
        if (next.points.size != cur.points.size) {
            persist("active.json", json.encodeToString(next))
            meterTolls(next, final = false)
        }
    }

    /** Finalizes the active trip. Returns the committed trip (null if no fixes were recorded). */
    fun commitActive(endedAt: Long, endName: String?): Trip? {
        val cur = _active.value ?: return null
        meterTolls(cur, final = true)
        synchronized(tollLock) { tollMeter = null }
        _active.value = null
        persist("active.json", "null")
        val trip = TripRecorder.finish(cur, endedAt, endName) ?: return null
        _trips.update { listOf(trip) + it.filterNot { t -> t.id == trip.id } }
        persist("trips.json", json.encodeToString(_trips.value))
        return trip
    }

    /** Drops an active trip without saving it (user pressed cancel). Tolls already paid stay paid. */
    fun discardActive() {
        synchronized(tollLock) { tollMeter = null }
        _active.value = null
        persist("active.json", "null")
    }

    // ---------------------------------------------------------------- toll gates

    /**
     * Local "Flazz sync": the gate meter watches the recorded track, and every Flazz tap it
     * detects is booked at the official tariff. After a restart the meter replays the active
     * trip; deterministic ids keep a gate from being booked twice.
     */
    private fun meterTolls(trip: ActiveTrip, final: Boolean) {
        synchronized(tollLock) {
            val meter = tollMeter?.takeIf { it.tripId == trip.id } ?: TollMeter(trip.id).also { tollMeter = it }
            bookTolls(meter.feed(trip.points, final))
        }
    }

    /** Books paying gate charges as Flazz spends with their mirrored expense, once per id. */
    fun bookTolls(charges: List<TollCharge>, notify: Boolean = true) {
        val paying = charges.filter { it.amountRp > 0L }
        if (paying.isEmpty()) return
        val fresh = paying.filterNot { isBooked(it.id) }.distinctBy { it.id }
        if (fresh.isEmpty()) return
        bookSpends(fresh.map(TollLedger::flazzTx), fresh.map(TollLedger::expense))
        if (!notify) return
        // The balance after each tap, when several are booked at once.
        val after = flazzCard(vehicleOfTrip(fresh.first().tripId))
        var pending = fresh.sumOf { it.amountRp }
        for (c in fresh.sortedBy { it.timeMs }) {
            pending -= c.amountRp
            _tollEvents.tryEmit(
                TollEvent(
                    id = c.id,
                    roadName = c.label,
                    amountRp = c.amountRp,
                    cardText = after.copy(balanceRp = after.balanceRp + pending).text,
                    timeMs = c.timeMs,
                    tripId = c.tripId,
                    plazaId = c.plaza.id,
                ),
            )
        }
    }

    private fun isBooked(id: String): Boolean = _flazz.value.any { it.id == id } || id in bookedTollIds()

    /** Every car's Flazz card with its current balance. */
    fun flazzCards(): List<FlazzCard> = FlazzCards.all(_flazz.value, _trips.value, _profiles.value)

    fun flazzCard(vehicleId: String): FlazzCard {
        val id = FlazzCards.carId(vehicleId)
        return flazzCards().firstOrNull { it.carId == id } ?: FlazzCard(id, "Kendaraan", 0L, hasBalance = false, named = true)
    }

    private fun flazzLedger(vehicleId: String): List<FlazzTx> =
        FlazzCards.ledgers(_flazz.value, _trips.value, _profiles.value)[FlazzCards.carId(vehicleId)].orEmpty()

    /** Tolls the car paid since its last balance check that are not in the ledger. Replays trips: off the main thread. */
    fun missedTolls(vehicleId: String): List<TollCharge> {
        val id = FlazzCards.carId(vehicleId)
        return FlazzCheck.missingTolls(flazzLedger(id), _trips.value.filter { FlazzCards.carId(it.vehicleId) == id }, bookedTollIds())
    }

    /** Sets the card to the balance the user read: missed tolls first, then what is left as parking. */
    fun closeFlazzCheck(vehicleId: String, actualRp: Long, topUpRp: Long, missed: List<TollCharge>, nowMs: Long) {
        val id = FlazzCards.carId(vehicleId)
        bookTolls(missed, notify = false)
        if (topUpRp > 0L) {
            addFlazz(FlazzTx(id = "topup-$nowMs", timeMs = nowMs - 1L, kind = KIND_TOPUP, amountRp = topUpRp, vehicleId = id))
        }
        val tx = FlazzCheck.closingTx(FlazzCheck.gap(flazzCard(id).balanceRp, 0L, 0L, actualRp), id, nowMs)
        addFlazz(
            tx,
            tx.expenseId?.let {
                Expense(id = it, timeMs = nowMs, amountRp = tx.amountRp, category = "Flazz", note = "Flazz · ${tx.category} — ${tx.note}", fromFlazz = true, vehicleId = id)
            },
        )
    }

    private fun vehicleOfTrip(tripId: String?): String {
        val trip = _active.value?.takeIf { it.id == tripId }?.vehicleId
            ?: _trips.value.firstOrNull { it.id == tripId }?.vehicleId
            ?: _profile.value.id
        return FlazzCards.carId(trip)
    }

    /** The trip turned out to be another car's: its taps were paid with that car's card. */
    private fun moveTripSpends(tripId: String, vehicleId: String) {
        if (_flazz.value.any { it.tripId == tripId && it.vehicleId != vehicleId }) {
            _flazz.update { list -> list.map { if (it.tripId == tripId) it.copy(vehicleId = vehicleId) else it } }
            persist("flazz.json", json.encodeToString(_flazz.value))
        }
        if (_expenses.value.any { it.fromFlazz && it.tripId == tripId && it.vehicleId != vehicleId }) {
            _expenses.update { list -> list.map { if (it.fromFlazz && it.tripId == tripId) it.copy(vehicleId = vehicleId) else it } }
            persist("expenses.json", json.encodeToString(_expenses.value))
        }
    }

    private fun bookSpends(newTxs: List<FlazzTx>, newExpenses: List<Expense>) {
        val txs = newTxs.map { it.copy(vehicleId = vehicleOfTrip(it.tripId)) }
        val expenses = newExpenses.map { it.copy(vehicleId = vehicleOfTrip(it.tripId)) }
        _flazz.update { (txs + it).sortedByDescending { t -> t.timeMs } }
        _expenses.update { (expenses + it).sortedByDescending { e -> e.timeMs } }
        persist("flazz.json", json.encodeToString(_flazz.value))
        persist("expenses.json", json.encodeToString(_expenses.value))
        rememberBookedTollIds(txs.map { it.id })
    }

    // ---------------------------------------------------------------- parking

    /**
     * Called when a trip starts: the car leaves its parking spot, so the stay is charged with the
     * tariff saved for that spot. Null when there was no stay, it was free or already booked.
     */
    fun settleParking(): ParkingEvent? {
        val stay = Parking.stays(_trips.value, _active.value, limit = 1, places = _parkingPlaces.value).firstOrNull() ?: return null
        // Only the stay that ends with the running trip.
        if (stay.toMs != _active.value?.points?.firstOrNull()?.t || isBooked(stay.id)) return null
        // Places without a tariff, or an unknown length of stay, are left to the regular balance check.
        val place = Parking.placeAt(_parkingPlaces.value, stay.lat, stay.lon) ?: return null
        val amount = bookParking(stay, place)
        return if (amount > 0L) ParkingEvent(stay, place.name, amount, flazzCard(stay.vehicleId).text) else null
    }

    /** Charges [stay] once with the tariff of [place]; returns the amount booked. */
    private fun bookParking(stay: ParkingStay, place: ParkingPlace): Long {
        val amount = Parking.fee(place, stay)
        if (amount <= 0L || isBooked(stay.id)) return 0L
        val tx = Parking.flazzTx(stay, place.name, amount)
        // Paid before the last balance check: that check already covered it.
        val ledger = flazzLedger(stay.vehicleId)
        if (ledger.any { it.id.startsWith(FlazzCheck.ID_PREFIX) } && tx.timeMs <= FlazzCheck.settledUntil(ledger)) return 0L
        bookSpends(listOf(tx), listOf(Parking.expense(stay, place.name, amount)))
        return amount
    }

    /** Saves a tariff and, when [chargeStay] is given, charges that stay with it. */
    fun saveParkingPlace(place: ParkingPlace, chargeStay: ParkingStay?) {
        _parkingPlaces.update { list -> list.filterNot { it.id == place.id } + place }
        persist("parking_places.json", json.encodeToString(_parkingPlaces.value))
        if (chargeStay != null) bookParking(chargeStay, place)
    }

    // Ids booked before, so a charge the user deleted is not booked again on replay.
    private fun bookedTollIds(): Set<String> =
        ctxPrefs().getString(PREF_TOLL_IDS, null)?.split(',')?.filterTo(HashSet()) { it.isNotBlank() } ?: emptySet()

    private fun rememberBookedTollIds(ids: List<String>) {
        val prev = ctxPrefs().getString(PREF_TOLL_IDS, null)?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
        val next = (prev + ids).distinct().takeLast(MAX_REMEMBERED_TOLL_IDS)
        ctxPrefs().edit().putString(PREF_TOLL_IDS, next.joinToString(",")).apply()
    }

    // ---------------------------------------------------------------- trips

    fun deleteTrip(id: String) {
        val tripCar = vehicleOfTrip(id)
        _trips.value.firstOrNull { it.id == id }?.receiptFile?.let { runCatching { File(dir, it).delete() } }
        _trips.update { list -> list.filterNot { it.id == id } }
        persist("trips.json", json.encodeToString(_trips.value))
        if (_expenses.value.any { it.tripId == id }) {
            _expenses.update { list -> list.map { if (it.tripId == id) it.copy(tripId = null) else it } }
            persist("expenses.json", json.encodeToString(_expenses.value))
        }
        if (_flazz.value.any { it.tripId == id }) {
            // Without its trip an entry could no longer be told apart by car.
            _flazz.update { list ->
                list.map { if (it.tripId == id) it.copy(tripId = null, vehicleId = it.vehicleId.ifBlank { tripCar }) else it }
            }
            persist("flazz.json", json.encodeToString(_flazz.value))
        }
    }

    /** Reassigns a trip to another car profile (the trip was driven in a different car). */
    fun setTripVehicle(id: String, vehicleId: String) {
        _trips.update { list -> list.map { if (it.id == id) it.copy(vehicleId = vehicleId) else it } }
        persist("trips.json", json.encodeToString(_trips.value))
        moveTripSpends(id, vehicleId)
    }

    fun setTripNote(id: String, note: String) {
        _trips.update { list -> list.map { if (it.id == id) it.copy(note = note) else it } }
        persist("trips.json", json.encodeToString(_trips.value))
    }

    fun setTripTag(id: String, tag: String) {
        _trips.update { list -> list.map { if (it.id == id) it.copy(tag = tag) else it } }
        persist("trips.json", json.encodeToString(_trips.value))
    }

    /** Saves a receipt photo into private storage and links it to the trip. */
    fun saveTripReceipt(id: String, bytes: ByteArray): Boolean {
        val trip = _trips.value.firstOrNull { it.id == id } ?: return false
        if (bytes.isEmpty() || bytes.size > 8 * 1024 * 1024) return false
        val receiptsDir = File(dir, "receipts").apply { mkdirs() }
        val rel = "receipts/${id}.jpg"
        return runCatching {
            File(dir, rel).writeBytes(bytes)
            _trips.update { list -> list.map { if (it.id == id) it.copy(receiptFile = rel) else it } }
            persist("trips.json", json.encodeToString(_trips.value))
            true
        }.getOrDefault(false)
    }

    fun clearTripReceipt(id: String) {
        val trip = _trips.value.firstOrNull { it.id == id } ?: return
        trip.receiptFile?.let { runCatching { File(dir, it).delete() } }
        _trips.update { list -> list.map { if (it.id == id) it.copy(receiptFile = null) else it } }
        persist("trips.json", json.encodeToString(_trips.value))
    }

    fun receiptFile(trip: Trip): File? = trip.receiptFile?.let { File(dir, it) }?.takeIf { it.exists() }

    // ---------------------------------------------------------------- expenses

    fun addExpense(expense: Expense) {
        _expenses.update { (listOf(expense) + it).sortedByDescending { e -> e.timeMs } }
        persist("expenses.json", json.encodeToString(_expenses.value))
    }

    fun deleteExpense(id: String) {
        _expenses.update { list -> list.filterNot { it.id == id } }
        persist("expenses.json", json.encodeToString(_expenses.value))
    }

    // ---------------------------------------------------------------- flazz

    /** Adds a Flazz top-up/spend and, for spends, its mirrored expense entry atomically. */
    fun addFavorite(fav: FavoritePlace) {
        _favorites.update { list ->
            (listOf(fav) + list.filterNot { it.id == fav.id }).sortedByDescending { it.createdAt }
        }
        persist("favorites.json", json.encodeToString(_favorites.value))
    }

    fun removeFavorite(id: String) {
        _favorites.update { list -> list.filterNot { it.id == id } }
        persist("favorites.json", json.encodeToString(_favorites.value))
    }

    fun addFlazzScan(scan: FlazzScan) {
        _scans.update { (listOf(scan) + it).sortedByDescending { s -> s.timeMs } }
        persist("flazz_scans.json", json.encodeToString(_scans.value))
    }

    fun addFlazz(tx: FlazzTx, linkedExpense: Expense? = null) {
        _flazz.update { (listOf(tx) + it).sortedByDescending { t -> t.timeMs } }
        persist("flazz.json", json.encodeToString(_flazz.value))
        if (linkedExpense != null) {
            _expenses.update { (listOf(linkedExpense) + it).sortedByDescending { e -> e.timeMs } }
            persist("expenses.json", json.encodeToString(_expenses.value))
        }
    }

    fun deleteFlazz(id: String) {
        val tx = _flazz.value.firstOrNull { it.id == id }
        _flazz.update { list -> list.filterNot { it.id == id } }
        persist("flazz.json", json.encodeToString(_flazz.value))
        val expenseId = tx?.expenseId
        if (expenseId != null && _expenses.value.any { it.id == expenseId }) {
            _expenses.update { list -> list.filterNot { it.id == expenseId } }
            persist("expenses.json", json.encodeToString(_expenses.value))
        }
    }

    // ---------------------------------------------------------------- car profile

    fun saveProfile(profile: CarProfile) {
        val id = profile.id.ifBlank { "car-" + java.util.UUID.randomUUID().toString() }
        val saved = profile.copy(id = id)
        // One Bluetooth device belongs to one car: unlink it from any other profile.
        val others = _profiles.value.filterNot { it.id == id }.map { p ->
            if (saved.bluetoothAddress.isNotBlank() && p.bluetoothAddress.equals(saved.bluetoothAddress, ignoreCase = true)) {
                p.copy(bluetoothAddress = "", bluetoothName = "")
            } else {
                p
            }
        }
        val next = others + saved
        _profiles.value = next
        _profile.value = saved
        ctxPrefs().edit().putString("active_vehicle_id", id).apply()
        persist("car_profiles.json", json.encodeToString(next))
        persist("car_profile.json", json.encodeToString(saved))
    }

    /**
     * The phone is connected to these Bluetooth devices: select the car linked to one of them and
     * move a trip that has just started to it. Returns that car, or null when none is linked.
     */
    fun applyCarBluetooth(connectedAddresses: Collection<String>, nowMs: Long): CarProfile? {
        val car = CarBluetoothPolicy.carFor(_profiles.value, connectedAddresses) ?: return null
        if (_profile.value.id != car.id) selectVehicle(car.id)
        val cur = _active.value
        if (cur != null && CarBluetoothPolicy.shouldRetag(cur, car.id, nowMs)) {
            val next = cur.copy(vehicleId = car.id)
            _active.value = next
            persist("active.json", json.encodeToString(next))
            moveTripSpends(cur.id, car.id)
        }
        return car
    }

    /** Whether the low Flazz balance warning was already shown for the current low spell. */
    var flazzLowWarned: Set<String>
        get() = ctxPrefs().getStringSet(PREF_FLAZZ_LOW_WARNED, null).orEmpty().toSet()
        set(value) {
            ctxPrefs().edit().putStringSet(PREF_FLAZZ_LOW_WARNED, value).apply()
        }

    fun selectVehicle(id: String) {
        val target = _profiles.value.firstOrNull { it.id == id } ?: return
        _profile.value = target
        ctxPrefs().edit().putString("active_vehicle_id", id).apply()
        persist("car_profile.json", json.encodeToString(target))
    }

    fun deleteVehicle(id: String) {
        val remaining = _profiles.value.filterNot { it.id == id }
        if (remaining.isEmpty()) return
        _profiles.value = remaining
        if (_profile.value.id == id) {
            val next = remaining.first()
            _profile.value = next
            ctxPrefs().edit().putString("active_vehicle_id", next.id).apply()
            persist("car_profile.json", json.encodeToString(next))
        }
        persist("car_profiles.json", json.encodeToString(remaining))
    }

    // ---------------------------------------------------------------- backup & restore

    /** Full export bundle: all completed trips, Bensin & Flazz ledgers, profile and NFC scans. */
    fun exportBundle(): BackupBundle = BackupBundle(
        exportedAt = System.currentTimeMillis(),
        trips = _trips.value,
        expenses = _expenses.value,
        flazz = _flazz.value,
        profile = _profile.value,
        flazzScans = _scans.value,
        favorites = _favorites.value,
        carProfiles = _profiles.value,
        parkingPlaces = _parkingPlaces.value,
    )

    /** Replaces local data with a validated backup bundle. In-progress active trip is cleared. */
    fun restoreBundle(bundle: BackupBundle) {
        _trips.value = bundle.trips.sortedByDescending { it.startedAt }
        _expenses.value = bundle.expenses.sortedByDescending { it.timeMs }
        _flazz.value = bundle.flazz.sortedByDescending { it.timeMs }
        val restoredProfiles = if (bundle.carProfiles.isNotEmpty()) bundle.carProfiles else listOf(bundle.profile.copy(id = bundle.profile.id.ifBlank { DEFAULT_CAR_ID }))
        _profiles.value = restoredProfiles
        _profile.value = restoredProfiles.firstOrNull { it.id == bundle.profile.id } ?: restoredProfiles.first()
        ctxPrefs().edit().putString("active_vehicle_id", _profile.value.id).apply()
        _scans.value = bundle.flazzScans.sortedByDescending { it.timeMs }
        _favorites.value = bundle.favorites.sortedByDescending { it.createdAt }
        _parkingPlaces.value = bundle.parkingPlaces
        persist("parking_places.json", json.encodeToString(_parkingPlaces.value))
        _active.value = null
        persist("trips.json", json.encodeToString(_trips.value))
        persist("expenses.json", json.encodeToString(_expenses.value))
        persist("flazz.json", json.encodeToString(_flazz.value))
        persist("car_profile.json", json.encodeToString(_profile.value))
        persist("car_profiles.json", json.encodeToString(_profiles.value))
        persist("flazz_scans.json", json.encodeToString(_scans.value))
        persist("favorites.json", json.encodeToString(_favorites.value))
        persist("active.json", "null")
    }

    // ---------------------------------------------------------------- io

    private fun persist(name: String, text: String) {
        scope.launch {
            ioMutex.withLock {
                runCatching {
                    val tmp = File(dir, "$name.tmp")
                    tmp.writeText(text)
                    val dst = File(dir, name)
                    if (!tmp.renameTo(dst)) {
                        dst.writeText(text)
                        tmp.delete()
                    }
                }
            }
        }
    }

    private inline fun <reified T> readList(name: String): List<T> = runCatching {
        val f = File(dir, name)
        if (!f.exists()) emptyList() else json.decodeFromString<List<T>>(f.readText())
    }.getOrDefault(emptyList())

    /** Waits until initial files are loaded (used by the recorder service). */
    suspend fun awaitLoaded() {
        while (!_loaded.value) kotlinx.coroutines.delay(20L)
    }
}

private const val PREF_TOLL_IDS = "toll_booked_ids"
private const val PREF_FLAZZ_LOW_WARNED = "flazz_low_warned_cars"
private const val MAX_REMEMBERED_TOLL_IDS = 400

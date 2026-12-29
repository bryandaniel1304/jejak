package app.jejak.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.IntentFilter
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.car.app.connection.CarConnection
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import app.jejak.JejakApp
import app.jejak.MainActivity
import app.jejak.R
import app.jejak.data.AutoTrackPolicy
import app.jejak.data.FixFilter
import app.jejak.data.FlazzCard
import app.jejak.data.FlazzCards
import app.jejak.data.FlazzLowBalance
import app.jejak.data.JejakStore
import app.jejak.data.LatLon
import app.jejak.data.MapServices
import app.jejak.data.ParkingEvent
import app.jejak.data.TollEvent
import app.jejak.data.TrackPoint
import app.jejak.data.formatDistance
import app.jejak.data.formatDuration
import app.jejak.data.formatRp
import app.jejak.data.formatSpeed
import app.jejak.data.haversineM
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * Always-on automatic trip tracker.
 *
 * No manual start/stop: while idle it watches a slow real location stream; when
 * the phone actually moves away from where it was parked, a trip starts and
 * the stream switches to road-speed recording. When the phone has not moved for
 * 15 minutes the trip is finalized and saved, the recorder goes back to idle,
 * and the next movement automatically starts a new trip.
 */
class AutoTrackService : Service() {

    private enum class Mode { STANDBY, IDLE, ACTIVE, FINALIZING }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var store: JejakStore
    private lateinit var services: MapServices
    private lateinit var lm: LocationManager

    private var mode = Mode.STANDBY
    private var started = false
    private var ready = false
    private var tracking = false
    private var aaConnected = false
    private var manualEnabled = true
    private var connectionLiveData: LiveData<Int>? = null
    private var listening = false
    private var listeningInterval = -1L
    private var notificationJob: Job? = null
    private var lastNotifTitle: String? = null
    private var lastNotifText: String? = null
    private var lastNotifAt = 0L
    private var stationaryTimeoutMs = AutoTrackPolicy.STATIONARY_TIMEOUT_MS

    private var pendingDestination: String? = null
    private var startNameResolved = false

    // idle watching
    private var idleAnchor: LatLon? = null
    private var idleAnchorAt = 0L
    private var idleLastFix: TrackPoint? = null
    private var idleMoveStreak = 0

    // active recording
    private var stillAnchor: LatLon? = null
    private var lastMovementAt = 0L
    private var activeSinceMs = 0L
    private var lastFixPoint: TrackPoint? = null
    private val fixFilter = FixFilter(preciseFreshMs = FixFilter.TRACK_PRECISE_FRESH_MS)
    private var pendingFix: Location? = null

    private val listener = LocationListener { loc -> onLocation(loc) }

    // The car's Bluetooth connecting selects that car (Profil → Bluetooth mobil).
    private var carBluetoothReceiver: BroadcastReceiver? = null

    private val connectionObserver = Observer<Int> { type ->
        onConnectionChanged(type != null && type != CarConnection.CONNECTION_TYPE_NOT_CONNECTED)
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as JejakApp
        store = app.store
        services = app.services
        lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        manualEnabled = AutoTrackState.manualEnabled.value
        createChannel()
        // Real Android Auto / Android Automotive connection state from the Car App Library.
        runCatching {
            val live = CarConnection(this).type
            connectionLiveData = live
            live.observeForever(connectionObserver)
        }
    }

    private fun onConnectionChanged(connected: Boolean) {
        aaConnected = connected
        AutoTrackState.aaConnected.value = connected
        if (ready && connected) refreshCarBluetooth()
        if (ready) reconcile()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!hasLocationPermission()) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Debug builds only: lets adb shorten the 15-minute stationary timeout for verification.
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 && intent != null) {
            val override = intent.getLongExtra(EXTRA_DEBUG_STATIONARY_TIMEOUT_MS, 0L)
            if (override > 0L) stationaryTimeoutMs = override.coerceAtLeast(1_000L)
        }
        when (intent?.action) {
            ACTION_SET_ENABLED -> {
                val enabled = intent.getBooleanExtra(EXTRA_ENABLED, manualEnabled)
                manualEnabled = enabled
                AutoTrackState.setManual(this, enabled)
                if (ready) reconcile()
            }
            ACTION_SET_DESTINATION -> {
                pendingDestination = intent.getStringExtra(EXTRA_DESTINATION)?.takeIf { it.isNotBlank() }
                if (ready) store.setActiveDestination(pendingDestination)
            }
            ACTION_CLEAR_DESTINATION -> pendingDestination = null
        }
        val (title, text) = notificationContent()
        rememberPosted(title, text)
        startForegroundCompat(buildNotification(title, text))
        running = true
        AutoTrackWatchdog.schedule(this)
        ensureStarted()
        return START_STICKY
    }

    private fun ensureStarted() {
        if (started) return
        started = true
        scope.launch {
            store.awaitLoaded()
            ready = true
            manualEnabled = AutoTrackState.manualEnabled.value
            registerCarBluetooth()
            refreshCarBluetooth()
            launch {
                combine(store.flazz, store.trips, store.profiles) { flazz, trips, cars -> FlazzCards.all(flazz, trips, cars) }
                    .distinctUntilChanged()
                    .collect { cards -> cards.forEach(::checkFlazzLow) }
            }
            beginTracking()
            if (notificationJob?.isActive != true) startNotificationLoop()
            startStationaryWatchdog()
        }
        scope.launch { store.tollEvents.collect { postTollNotice(it) } }
    }

    /** Auto tracking is allowed only while Android Auto is connected and the manual switch is on. */
    private fun canTrack(): Boolean =
        AutoTrackPolicy.shouldTrack(aaConnected, manualEnabled) && hasLocationPermission()

    private fun beginTracking() {
        val should = canTrack()
        val existing = store.active.value
        val now = System.currentTimeMillis()
        when {
            existing != null && should -> {
                tracking = true
                adoptActive(existing, now)
                applyLocationRequests(force = true)
            }
            existing != null && !should -> {
                tracking = false
                finishActiveTrip(now)
            }
            should -> {
                tracking = true
                mode = Mode.IDLE
                idleAnchor = null
                idleLastFix = null
                idleMoveStreak = 0
                applyLocationRequests(force = true)
            }
            else -> {
                tracking = false
                mode = Mode.STANDBY
                stopLocationRequests()
            }
        }
        notifyNow()
    }

    /** Reacts to Android Auto connect/disconnect and the manual switch. */
    private fun reconcile() {
        val should = canTrack()
        val now = System.currentTimeMillis()
        if (mode == Mode.FINALIZING) {
            tracking = should
            return
        }
        if (should && !tracking) {
            tracking = true
            mode = Mode.IDLE
            idleAnchor = null
            idleLastFix = null
            idleMoveStreak = 0
            applyLocationRequests(force = true)
        } else if (!should && tracking) {
            tracking = false
            when (mode) {
                Mode.ACTIVE -> {
                    finishActiveTrip(now)
                    return
                }
                Mode.IDLE -> {
                    mode = Mode.STANDBY
                    stopLocationRequests()
                    idleAnchor = null
                    idleLastFix = null
                    idleMoveStreak = 0
                }
                else -> Unit
            }
        } else if (!should && mode == Mode.IDLE) {
            mode = Mode.STANDBY
            stopLocationRequests()
        } else if (should && mode == Mode.STANDBY) {
            mode = Mode.IDLE
            applyLocationRequests(force = true)
        }
        notifyNow()
    }

    /**
     * Ends a trip after 15 minutes without real movement even if the location
     * provider stops sending fixes (e.g. phone enters doze or loses GPS indoors).
     */
    private fun startStationaryWatchdog() {
        scope.launch {
            while (isActive) {
                delay(5_000L)
                if (!ready) continue
                val now = System.currentTimeMillis()
                when (mode) {
                    Mode.ACTIVE -> {
                        val cur = store.active.value ?: continue
                        if (cur.points.isNotEmpty()) {
                            if (AutoTrackPolicy.shouldFinish(lastMovementAt, now, stationaryTimeoutMs)) {
                                finishActiveTrip(now)
                            }
                        } else if (now - activeSinceMs > EMPTY_TRIP_GRACE_MS) {
                            lastFixPoint?.let { abortEmptyActive(it, now) }
                        }
                    }
                    Mode.IDLE -> Unit
                    Mode.STANDBY -> Unit
                    Mode.FINALIZING -> Unit
                }
            }
        }
    }

    // ------------------------------------------------------------ location

    private fun onLocation(location: Location) {
        if (!ready || !tracking) return
        val now = System.currentTimeMillis()
        val age = if (location.elapsedRealtimeNanos > 0L) {
            ((SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000L).coerceAtLeast(0L)
        } else {
            (now - location.time).coerceAtLeast(0L)
        }
        if (age > 30_000L) return
        val raw = TrackPoint(
            lat = location.latitude,
            lon = location.longitude,
            t = now - age,
            speedKmh = if (location.hasSpeed()) (location.speed * 3.6).toDouble().coerceAtLeast(0.0) else 0.0,
            accuracyM = if (location.hasAccuracy()) location.accuracy else 999f,
        )
        if (mode != Mode.FINALIZING) {
            // Several providers report at once; drop stray network fixes and jumps so they never
            // reach the trip (phantom distance) or the navigation (false "off route").
            val trusted = fixFilter.accept(
                FixFilter.Fix(raw.lat, raw.lon, raw.t, raw.accuracyM, raw.speedKmh, location.provider.orEmpty()),
            )
            if (!trusted) return
        }
        lastFixPoint = raw
        when (mode) {
            Mode.IDLE -> handleIdle(raw, now)
            Mode.ACTIVE -> handleActive(raw, now)
            Mode.FINALIZING -> pendingFix = location
            Mode.STANDBY -> Unit
        }
    }

    private fun handleIdle(raw: TrackPoint, now: Long) {
        val existing = store.active.value
        if (existing != null) {
            adoptActive(existing, now)
            return
        }
        if (raw.accuracyM > IDLE_MAX_ACCURACY_M) return
        val fix = LatLon(raw.lat, raw.lon)
        val anchor = idleAnchor
        if (anchor == null) {
            idleAnchor = fix
            idleAnchorAt = now
            idleLastFix = raw
            idleMoveStreak = 0
            return
        }
        val moved = AutoTrackPolicy.hasStartedMoving(anchor, fix, raw.accuracyM)
        if (moved) {
            idleMoveStreak++
            // Two consecutive moving fixes (or clear road speed) avoid GPS-drift false starts.
            if (idleMoveStreak >= 2 || raw.speedKmh >= 8.0) {
                idleMoveStreak = 0
                beginActiveTrip(raw, now)
            }
        } else {
            idleMoveStreak = 0
            idleLastFix = raw
            if (AutoTrackPolicy.shouldRebaseAnchor(idleAnchorAt, now)) {
                idleAnchor = fix
                idleAnchorAt = now
            }
        }
    }

    private fun beginActiveTrip(raw: TrackPoint, now: Long) {
        val seed = idleLastFix?.takeIf { prev ->
            prev.t <= raw.t && haversineM(LatLon(prev.lat, prev.lon), LatLon(raw.lat, raw.lon)) < 400.0
        }
        store.startActive(
            id = UUID.randomUUID().toString(),
            startedAt = seed?.t ?: raw.t,
            destinationName = pendingDestination,
            startedAtLabel = "",
        )
        if (seed != null) store.ingest(seed)
        if (seed == null || raw.t > seed.t) store.ingest(raw)

        mode = Mode.ACTIVE
        activeSinceMs = now
        stillAnchor = LatLon(raw.lat, raw.lon)
        lastMovementAt = now
        startNameResolved = false
        idleMoveStreak = 0
        applyLocationRequests(force = true)
        val first = store.active.value?.lastPoint
        if (first != null) resolveStartName(first)
        refreshCarBluetooth()
        store.settleParking()?.let { postParkingNotice(it) }
        // Low balance on this car's card: remind at the start of every trip, before the first toll gate.
        val card = store.flazzCard(store.active.value?.vehicleId.orEmpty())
        if (card.hasBalance && FlazzLowBalance.isLow(card.balanceRp)) postFlazzLow(card, tripStart = true)
        notifyNow()
    }

    private fun checkFlazzLow(card: FlazzCard) {
        val before = store.flazzLowWarned
        val (warn, warned) = FlazzLowBalance.step(card.hasBalance, card.balanceRp, card.carId in before)
        if (warned != card.carId in before) store.flazzLowWarned = if (warned) before + card.carId else before - card.carId
        if (warn) {
            postFlazzLow(card, tripStart = false)
        } else if (card.hasBalance && !FlazzLowBalance.isLow(card.balanceRp)) {
            runCatching { getSystemService(NotificationManager::class.java).cancel(card.carId, FLAZZ_LOW_NOTIF_ID) }
        }
    }

    /** Silent warning on its own channel, so the user can give it sound in Android settings. */
    private fun postFlazzLow(card: FlazzCard, tripStart: Boolean) {
        val openIntent = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = "Saldo Flazz " + (if (card.named) "${card.label} " else "") +
            if (card.balanceRp <= 0L) "habis" else "tinggal ${formatRp(card.balanceRp)}"
        val text = if (tripStart) {
            "Di bawah ${formatRp(FlazzLowBalance.LIMIT_RP)} · top up dulu sebelum masuk tol."
        } else {
            "Di bawah ${formatRp(FlazzLowBalance.LIMIT_RP)} · top up sebelum lewat tol berikutnya."
        }
        val notification = NotificationCompat.Builder(this, FLAZZ_LOW_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_route)
            .setColor(0xFFC2553D.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(openIntent)
            .build()
        runCatching { getSystemService(NotificationManager::class.java).notify(card.carId, FLAZZ_LOW_NOTIF_ID, notification) }
    }

    /** Selects the car whose Bluetooth the phone is connected to right now. */
    private fun refreshCarBluetooth() {
        if (!CarBluetooth.hasPermission(this)) return
        if (store.profiles.value.none { it.bluetoothAddress.isNotBlank() }) return
        CarBluetooth.connectedDevices(this) { addresses ->
            if (addresses.isNotEmpty()) store.applyCarBluetooth(addresses, System.currentTimeMillis())
        }
    }

    private fun registerCarBluetooth() {
        if (carBluetoothReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED || !ready) return
                val address = CarBluetooth.deviceAddress(intent) ?: return
                store.applyCarBluetooth(setOf(address), System.currentTimeMillis())
            }
        }
        // Sent by the Bluetooth stack (not the system uid), so the receiver must be exported;
        // ACL_CONNECTED is a protected broadcast that other apps cannot send.
        runCatching {
            ContextCompat.registerReceiver(
                this,
                receiver,
                IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED),
                ContextCompat.RECEIVER_EXPORTED,
            )
            carBluetoothReceiver = receiver
        }
    }

    private fun handleActive(raw: TrackPoint, now: Long) {
        val before = store.active.value
        if (before == null) {
            // Active trip was removed elsewhere: fall back to idle watching.
            mode = Mode.IDLE
            applyLocationRequests(force = true)
            return
        }
        store.ingest(raw)
        val cur = store.active.value ?: return

        if (raw.accuracyM <= STILL_MAX_ACCURACY_M) {
            val fix = LatLon(raw.lat, raw.lon)
            val anchor = stillAnchor
            if (anchor == null) {
                stillAnchor = fix
                lastMovementAt = now
            } else if (AutoTrackPolicy.movedEnough(anchor, fix)) {
                stillAnchor = fix
                lastMovementAt = now
            }
        }

        if (cur.points.isNotEmpty()) {
            if (cur.destinationName == null && pendingDestination != null) {
                store.setActiveDestination(pendingDestination)
            }
            if (!startNameResolved) resolveStartName(cur.lastPoint!!)
            if (AutoTrackPolicy.shouldFinish(lastMovementAt, now, stationaryTimeoutMs)) {
                finishActiveTrip(now)
            }
        } else if (now - activeSinceMs > EMPTY_TRIP_GRACE_MS) {
            // Movement was detected but no accurate GPS fix arrived: do not keep an empty trip.
            abortEmptyActive(raw, now)
        }
    }

    private fun abortEmptyActive(raw: TrackPoint, now: Long) {
        store.discardActive()
        if (!tracking) {
            mode = Mode.STANDBY
            stopLocationRequests()
            notifyNow()
            return
        }
        mode = Mode.IDLE
        startNameResolved = false
        idleAnchor = LatLon(raw.lat, raw.lon)
        idleAnchorAt = now
        idleLastFix = raw
        idleMoveStreak = 0
        applyLocationRequests(force = true)
        notifyNow()
    }

    private fun adoptActive(active: app.jejak.data.ActiveTrip, now: Long) {
        mode = Mode.ACTIVE
        activeSinceMs = now
        lastMovementAt = now
        stillAnchor = active.lastPoint?.let { LatLon(it.lat, it.lon) }
        idleAnchor = null
        if (active.destinationName == null && pendingDestination != null) {
            store.setActiveDestination(pendingDestination)
        }
        if (active.startName == null) {
            active.lastPoint?.let { resolveStartName(it) } ?: run { startNameResolved = false }
        } else {
            startNameResolved = true
        }
    }

    private fun finishActiveTrip(now: Long) {
        mode = Mode.FINALIZING
        pendingFix = null
        if (tracking && canTrack()) applyLocationRequests(force = true) else stopLocationRequests()
        scope.launch {
            val last = store.active.value?.lastPoint
            val endName = if (last != null) {
                withTimeoutOrNull(4_000L) { services.reverse(last.lat, last.lon) }
            } else {
                null
            }
            store.commitActive(now, endName)
            val anchorPoint = lastFixPoint ?: last
            idleAnchor = anchorPoint?.let { LatLon(it.lat, it.lon) }
            idleAnchorAt = System.currentTimeMillis()
            idleLastFix = anchorPoint
            idleMoveStreak = 0
            stillAnchor = null
            startNameResolved = false
            pendingDestination = null
            if (canTrack()) {
                tracking = true
                mode = Mode.IDLE
                applyLocationRequests(force = true)
            } else {
                tracking = false
                mode = Mode.STANDBY
                stopLocationRequests()
            }
            notifyNow()
            val queued = pendingFix
            pendingFix = null
            if (queued != null && mode != Mode.STANDBY) onLocation(queued)
        }
    }

    private fun resolveStartName(point: TrackPoint) {
        startNameResolved = true
        scope.launch {
            val name = withTimeoutOrNull(5_000L) { services.reverse(point.lat, point.lon) }
            if (!name.isNullOrBlank() && store.active.value != null) {
                store.setActiveStartName(name)
            }
        }
    }

    private fun stopLocationRequests() {
        runCatching { lm.removeUpdates(listener) }
        listening = false
        listeningInterval = -1L
    }

    @SuppressLint("MissingPermission")
    private fun applyLocationRequests(force: Boolean = false) {
        if (!hasLocationPermission() || !tracking || mode == Mode.STANDBY) {
            stopLocationRequests()
            return
        }
        val interval = if (mode == Mode.ACTIVE) AutoTrackPolicy.ACTIVE_INTERVAL_MS else AutoTrackPolicy.IDLE_INTERVAL_MS
        if (!force && listening && interval == listeningInterval) return
        runCatching { lm.removeUpdates(listener) }
        listening = false
        listeningInterval = interval
        // No distance filter: the precise GPS stream must keep flowing while the car waits at a
        // light, otherwise FixFilter would hand the position to coarse network fixes.
        val minDistance = 0f
        val enabled = runCatching { lm.getProviders(true) }.getOrDefault(emptyList())
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && enabled.contains("fused")) add("fused")
            if (enabled.contains(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
            if (enabled.contains(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
        }
        var ok = false
        providers.forEach { provider ->
            runCatching {
                lm.requestLocationUpdates(provider, interval, minDistance, listener, Looper.getMainLooper())
                ok = true
            }
        }
        listening = ok
    }

    // ------------------------------------------------------------ notification

    private fun startNotificationLoop() {
        notificationJob?.cancel()
        notificationJob = scope.launch {
            while (isActive) {
                notifyIfChanged()
                delay(2_000L)
            }
        }
    }

    /** Posts the notification at once: for state changes the service makes itself. */
    private fun notifyNow() {
        val (title, text) = notificationContent()
        post(title, text)
    }

    /**
     * Periodic tick: re-posts only when what the notification says has changed (see
     * [AutoTrackPolicy.shouldRepostNotification]). Re-posting an unchanged notification every
     * 2 s kept the launcher and SystemUI busy for nothing while waiting for Android Auto.
     */
    private fun notifyIfChanged() {
        val (title, text) = notificationContent()
        val sinceLast = SystemClock.elapsedRealtime() - lastNotifAt
        if (AutoTrackPolicy.shouldRepostNotification(lastNotifTitle, lastNotifText, title, text, sinceLast)) {
            post(title, text)
        }
    }

    private fun post(title: String, text: String) {
        rememberPosted(title, text)
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(title, text)) }
    }

    /** Silent heads-up that the gate meter deducted a toll from the Flazz balance. */
    private fun postTollNotice(event: TollEvent) {
        val openIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_route)
            .setColor(0xFF0E7C66.toInt())
            .setContentTitle("Tap Flazz −${formatRp(event.amountRp)}")
            .setContentText("${event.roadName} · ${event.cardText}")
            .setSilent(true)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .build()
        runCatching { getSystemService(NotificationManager::class.java).notify(TOLL_NOTIF_ID, notification) }
    }

    private fun postParkingNotice(event: ParkingEvent) {
        val openIntent = PendingIntent.getActivity(
            this,
            3,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val length = event.stay.lengthText
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_route)
            .setColor(0xFF0E7C66.toInt())
            .setContentTitle("Parkir −${formatRp(event.amountRp)}")
            .setContentText("${event.name} · $length · ${event.cardText}")
            .setSilent(true)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .build()
        runCatching { getSystemService(NotificationManager::class.java).notify(PARKING_NOTIF_ID, notification) }
    }

    private fun rememberPosted(title: String, text: String) {
        lastNotifTitle = title
        lastNotifText = text
        lastNotifAt = SystemClock.elapsedRealtime()
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Auto-track perjalanan",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Status pelacakan otomatis Jejak: siap melacak atau sedang merekam perjalanan"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        // Shown in the status bar, but without sound or vibration unless the user turns them on.
        val low = NotificationChannel(
            FLAZZ_LOW_CHANNEL_ID,
            "Saldo Flazz menipis",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Peringatan saat saldo Flazz di Jejak di bawah ${formatRp(FlazzLowBalance.LIMIT_RP)}"
            setSound(null, null)
            enableVibration(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(low)
    }

    /** Title and text the ongoing notification should show for the current state. */
    private fun notificationContent(): Pair<String, String> {
        val active = store.active.value
        val title: String
        val text: String
        if (active != null && tracking) {
            title = active.destinationName?.let { "Menuju $it" } ?: "Merekam perjalanan otomatis"
            text = if (active.points.isEmpty()) {
                "Mencari sinyal GPS…"
            } else {
                "${formatDistance(active.distanceM)} · ${formatSpeed(active.currentSpeedKmh)} · berhenti otomatis setelah diam 15 mnt"
            }
        } else if (!manualEnabled) {
            title = "Auto-track dimatikan"
            text = "Nyalakan lagi sakelar auto-track di aplikasi Jejak."
        } else if (!aaConnected) {
            title = "Menunggu Android Auto"
            text = "Auto-track hanya aktif saat HP terhubung ke Android Auto."
        } else {
            title = "Jejak auto-track aktif"
            text = "Perjalanan tercatat otomatis saat kamu bergerak."
        }
        return title to text
    }

    private fun buildNotification(title: String, text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_route)
            .setColor(0xFF0E7C66.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun onDestroy() {
        running = false
        runCatching { connectionLiveData?.removeObserver(connectionObserver) }
        carBluetoothReceiver?.let { r -> runCatching { unregisterReceiver(r) } }
        carBluetoothReceiver = null
        runCatching { lm.removeUpdates(listener) }
        notificationJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "jejak_autotrack"
        private const val NOTIF_ID = 4201
        private const val TOLL_NOTIF_ID = 4202
        private const val FLAZZ_LOW_NOTIF_ID = 4203
        private const val PARKING_NOTIF_ID = 4204
        private const val FLAZZ_LOW_CHANNEL_ID = "jejak_flazz_low"
        private const val IDLE_MAX_ACCURACY_M = 45f
        private const val STILL_MAX_ACCURACY_M = 80f
        private const val EMPTY_TRIP_GRACE_MS = 90_000L

        const val ACTION_ENSURE = "app.jejak.action.ENSURE_AUTO_TRACK"
        const val ACTION_SET_ENABLED = "app.jejak.action.SET_AUTO_TRACK_ENABLED"
        const val EXTRA_ENABLED = "enabled"
        const val ACTION_SET_DESTINATION = "app.jejak.action.SET_DESTINATION"
        const val ACTION_CLEAR_DESTINATION = "app.jejak.action.CLEAR_DESTINATION"
        const val EXTRA_DESTINATION = "destination"
        const val EXTRA_DEBUG_STATIONARY_TIMEOUT_MS = "debug_stationary_timeout_ms"

        /** True while the tracker runs in this process; read by [AutoTrackWatchdog]. */
        @Volatile
        var running = false
            private set

        fun hasLocationPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        /** Starts (or keeps alive) the always-on auto tracker. No-op without location permission. */
        fun ensureRunning(context: Context) {
            if (!hasLocationPermission(context)) return
            val intent = Intent(context, AutoTrackService::class.java).setAction(ACTION_ENSURE)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        /** Manual auto-track switch; service reconciles with the real Android Auto connection state. */
        fun setManualEnabled(context: Context, enabled: Boolean) {
            AutoTrackState.setManual(context, enabled)
            if (!hasLocationPermission(context)) return
            val intent = Intent(context, AutoTrackService::class.java)
                .setAction(ACTION_SET_ENABLED)
                .putExtra(EXTRA_ENABLED, enabled)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        /** Tells the auto tracker which destination the user navigated to, so the trip gets it. */
        fun setDestination(context: Context, name: String) {
            if (!hasLocationPermission(context)) return
            val intent = Intent(context, AutoTrackService::class.java)
                .setAction(ACTION_SET_DESTINATION)
                .putExtra(EXTRA_DESTINATION, name)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun clearDestination(context: Context) {
            if (!hasLocationPermission(context)) return
            val intent = Intent(context, AutoTrackService::class.java).setAction(ACTION_CLEAR_DESTINATION)
            runCatching { context.startService(intent) }
        }
    }
}

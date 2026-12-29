package app.jejak.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jejak.data.ActiveTrip
import app.jejak.data.DepartureReminder
import app.jejak.data.FavoritePlace
import app.jejak.data.Routine
import app.jejak.data.RoutineDetector
import app.jejak.data.Trip
import app.jejak.data.dailyStats
import app.jejak.data.dayShortLabel
import app.jejak.data.expenseTotal
import app.jejak.data.FlazzCard
import app.jejak.data.FlazzCards
import app.jejak.data.formatAge
import app.jejak.data.formatClock
import app.jejak.data.formatCoords
import app.jejak.data.formatDistance
import app.jejak.data.formatDuration
import app.jejak.data.formatTime
import app.jejak.service.DepartureStore
import app.jejak.data.formatDuration
import app.jejak.data.formatRp
import app.jejak.data.formatSpeed
import app.jejak.data.fuelTotal
import app.jejak.data.startOfTodayMs
import app.jejak.ui.components.AnimatedBar
import app.jejak.ui.components.JejakButton
import app.jejak.ui.components.JejakButtonVariant
import app.jejak.ui.components.Kicker
import app.jejak.ui.components.PaperCard
import app.jejak.ui.components.PillTag
import app.jejak.ui.components.RoundIconButton
import app.jejak.ui.components.SectionTitle
import app.jejak.ui.components.StatBlock
import app.jejak.ui.components.TripCard
import app.jejak.ui.components.rememberNow
import app.jejak.ui.theme.LocalJejakColors
import app.jejak.ui.theme.Lora
import app.jejak.viewmodel.JejakViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val OWNER_HOME = "home"
private const val PREFS = "jejak_prefs"
private const val KEY_LOCATION_ASKED = "location_prompted"
private const val KEY_NOTIF_ASKED = "notif_prompted"

@Composable
fun HomeScreen(
    vm: JejakViewModel,
    bottomInset: Dp,
    onOpenMap: () -> Unit,
    onOpenMoney: () -> Unit,
    onOpenTrips: () -> Unit,
    onOpenTrip: (String) -> Unit,
    onOpenProfile: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    onOpenReports: () -> Unit = {},
    onOpenFavorites: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val trips by vm.trips.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    val aaConnected by vm.aaConnected.collectAsStateWithLifecycle()
    val manualEnabled by vm.autoTrackManual.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val reminders by DepartureStore.reminders.collectAsStateWithLifecycle()
    val expenses by vm.expenses.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val flazz by vm.flazz.collectAsStateWithLifecycle()
    val fix by vm.location.fix.collectAsStateWithLifecycle()
    val place by vm.location.place.collectAsStateWithLifecycle()
    val servicesEnabled by vm.location.servicesEnabled.collectAsStateWithLifecycle()
    val now by rememberNow()
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    var hasPermission by remember { mutableStateOf(vm.location.hasPermission()) }
    var hasBackground by remember { mutableStateOf(vm.location.hasBackgroundPermission()) }
    var askedOnce by remember { mutableStateOf(prefs.getBoolean(KEY_LOCATION_ASKED, false)) }

    // "Allow all the time" keeps location flowing when the phone screen is off during an Android Auto drive.
    // Android 11+ answers this request with the app's location settings page, not a dialog.
    val backgroundLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        hasBackground = vm.location.hasBackgroundPermission()
    }
    fun askBackgroundLocation() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* auto-track keeps running even if notifications are muted */ }

    fun activateAutoTrack() {
        if (!vm.location.hasPermission()) return
        vm.ensureAutoTrack()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean(KEY_NOTIF_ASKED, false)
        ) {
            prefs.edit().putBoolean(KEY_NOTIF_ASKED, true).apply()
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hasPermission = vm.location.hasPermission()
        vm.location.refreshNow()
        if (hasPermission) activateAutoTrack()
    }
    fun askLocation() {
        prefs.edit().putBoolean(KEY_LOCATION_ASKED, true).apply()
        askedOnce = true
        permissionLauncher.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
        )
    }

    // Ask for precise location exactly once on first launch.
    LaunchedEffect(Unit) {
        if (!vm.location.hasPermission() && !prefs.getBoolean(KEY_LOCATION_ASKED, false)) {
            askLocation()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    hasPermission = vm.location.hasPermission()
                    hasBackground = vm.location.hasBackgroundPermission()
                    vm.location.acquire(OWNER_HOME)
                    if (hasPermission) activateAutoTrack()
                }
                Lifecycle.Event.ON_PAUSE -> vm.location.release(OWNER_HOME)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            hasPermission = vm.location.hasPermission()
            vm.location.acquire(OWNER_HOME)
            if (hasPermission) activateAutoTrack()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.location.release(OWNER_HOME)
        }
    }

    val todayStart = startOfTodayMs(now)
    val routines = remember(trips, todayStart) { RoutineDetector.detect(trips, System.currentTimeMillis()) }
    val todayEnd = todayStart + 86_400_000L
    val todayTrips = trips.filter { it.startedAt in todayStart until todayEnd }
    val todayDistance = todayTrips.sumOf { it.distanceM }
    val todayFuel = fuelTotal(expenses, todayStart, todayEnd)
    val flazzCard = remember(flazz, trips, profiles, profile.id) {
        val cards = FlazzCards.all(flazz, trips, profiles)
        cards.firstOrNull { it.carId == FlazzCards.carId(profile.id) }
    }
    val week = dailyStats(trips, expenses, now, 7)
    val weekMax = week.maxOfOrNull { it.distanceM } ?: 0.0
    val weekTotal = week.sumOf { it.distanceM }
    val weekTrips = week.sumOf { it.tripCount }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 14.dp,
            bottom = bottomInset + 28.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "header") { HomeHeader(now, onOpenProfile, onOpenBackup) }

        item(key = "hero") {
            AutoTrackHero(
                active = active,
                now = now,
                manualEnabled = manualEnabled,
                aaConnected = aaConnected,
                onOpenMap = onOpenMap,
            )
        }

        item(key = "autotrack-toggle") {
            AutoTrackToggleCard(
                manualEnabled = manualEnabled,
                aaConnected = aaConnected,
                onToggle = { vm.setAutoTrackEnabled(it) },
            )
        }

        item(key = "location") {
            LocationCard(
                hasPermission = hasPermission,
                needsBackground = hasPermission && !hasBackground,
                onAskBackground = { askBackgroundLocation() },
                servicesEnabled = servicesEnabled,
                place = place,
                fix = fix,
                now = now,
                askedOnce = askedOnce,
                onAsk = { askLocation() },
                onOpenAppSettings = { context.openAppSettings() },
                onOpenLocationSettings = { context.openLocationSettings() },
                onRefresh = { vm.location.refreshNow() },
            )
        }

        item(key = "today") {
            TodayCard(
                distanceM = todayDistance,
                fuelRp = todayFuel,
                hasElectric = profiles.any { it.isElectric },
                flazzCard = flazzCard,
                tripCount = todayTrips.size,
                onOpenMoney = onOpenMoney,
            )
        }

        if (favorites.isNotEmpty()) {
            item(key = "favorites-quick") {
                FavoritesQuickCard(
                    favorites = favorites,
                    onRoute = { fav ->
                        vm.routeToFavorite(fav)
                        onOpenMap()
                    },
                    onManage = onOpenFavorites,
                )
            }
        }

        if (routines.isNotEmpty()) {
            item(key = "routines") {
                RoutinesCard(
                    routines = routines,
                    favorites = favorites,
                    onRouteFavorite = { fav ->
                        vm.routeToFavorite(fav)
                        onOpenMap()
                    },
                    onManage = onOpenFavorites,
                )
            }
        }

        if (reminders.isNotEmpty()) {
            item(key = "departure-reminders") {
                DepartureRemindersCard(
                    reminders = reminders,
                    onCancel = { reminder -> DepartureStore.remove(context, reminder.id) },
                )
            }
        }

        item(key = "reports-entry") {
            PaperCard(onClick = onOpenReports, contentPadding = 16.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(colors.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Route, contentDescription = null, tint = colors.onSecondaryContainer, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Laporan & insight", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                        Text(
                            "Mingguan & bulanan otomatis · notifikasi tiap Senin 08.00 & awal bulan",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item(key = "week") {
            WeekChartCard(
                stats = week,
                maxMeters = weekMax,
                totalMeters = weekTotal,
                tripCount = weekTrips,
            )
        }

        if (trips.isNotEmpty()) {
            item(key = "recent-title") {
                SectionTitle(
                    kicker = "RIWAYAT",
                    title = "Perjalanan terakhir",
                    action = if (trips.size > 2) "Semua" else null,
                    onAction = onOpenTrips,
                )
            }
            items(trips.take(2).size, key = { "trip-${trips[it].id}" }) { i ->
                val trip = trips[i]
                TripCard(trip = trip, onClick = { onOpenTrip(trip.id) })
            }
        } else {
            item(key = "recent-empty") {
                PaperCard(contentPadding = 18.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(colors.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Route, contentDescription = null, tint = colors.onSecondaryContainer, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Belum ada perjalanan tercatat", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                            Text(
                                "Tidak perlu tekan apa pun. Begitu kamu bergerak, Jejak mulai merekam dan berhenti sendiri setelah diam 15 menit.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item(key = "footer") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Kicker("Peta © Google Maps", color = colors.onSurfaceVariant)
                Spacer(Modifier.height(3.dp))
                Text(
                    "Rute, pencarian & nama tempat: Google Maps · Semua catatan tersimpan di HP ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }

}

@Composable
private fun HomeHeader(now: Long, onOpenProfile: () -> Unit, onOpenBackup: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dateText = remember(now / 60_000L) {
        val fmt = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale("id", "ID"))
        val raw = fmt.format(Instant.ofEpochMilli(now).atZone(ZoneId.of("Asia/Jakarta")))
        raw.replaceFirstChar { it.uppercase() }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Kicker("Jurnal jalan pribadi")
            Text(
                text = "Jejak",
                style = MaterialTheme.typography.displayMedium.copy(fontFamily = Lora, fontWeight = FontWeight.Bold),
                color = colors.onBackground,
            )
        }
        Text(
            text = dateText,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier
                .padding(bottom = 10.dp)
                .width(100.dp),
        )
        Spacer(Modifier.width(4.dp))
        RoundIconButton(
            icon = Icons.Rounded.Backup,
            contentDescription = "Backup & ekspor",
            onClick = onOpenBackup,
        )
        Spacer(Modifier.width(6.dp))
        RoundIconButton(
            icon = Icons.Rounded.DirectionsCar,
            contentDescription = "Profil mobil",
            onClick = onOpenProfile,
        )
    }
}

@Composable
private fun FavoritesQuickCard(
    favorites: List<FavoritePlace>,
    onRoute: (FavoritePlace) -> Unit,
    onManage: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    PaperCard(contentPadding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Kicker("Tujuan favorit")
            Spacer(Modifier.weight(1f))
            Text(
                text = "Kelola",
                style = MaterialTheme.typography.labelMedium,
                color = colors.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onManage() }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            favorites.forEach { fav ->
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.surfaceContainerHigh)
                        .clickable { onRoute(fav) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Star, contentDescription = null, tint = extras.gold, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(fav.name, style = MaterialTheme.typography.labelLarge, color = colors.onSurface, maxLines = 1)
                    }
                    Text(
                        text = "Rute sekali ketuk",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun RoutinesCard(
    routines: List<Routine>,
    favorites: List<FavoritePlace>,
    onRouteFavorite: (FavoritePlace) -> Unit,
    onManage: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    PaperCard(contentPadding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Kicker("Perjalanan rutin")
            Spacer(Modifier.weight(1f))
            Text(
                text = "Favorit",
                style = MaterialTheme.typography.labelMedium,
                color = colors.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onManage() }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text("Kebiasaan dari riwayat perjalananmu", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        routines.forEach { routine ->
            val fav = favorites.firstOrNull { it.name.equals(routine.name, ignoreCase = true) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(routine.name, style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1)
                    Text(
                        text = "${routine.visitCount}× · biasanya berangkat ±${routine.departLabel} · ${routine.daysLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                if (fav != null) {
                    Text(
                        text = "Rute",
                        style = MaterialTheme.typography.labelLarge,
                        color = extras.teal,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(extras.tealSoft)
                            .clickable { onRouteFavorite(fav) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                } else {
                    Text(
                        text = "belum favorit",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DepartureRemindersCard(
    reminders: List<DepartureReminder>,
    onCancel: (DepartureReminder) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    PaperCard(contentPadding = 14.dp, borderColor = extras.gold.copy(alpha = 0.45f)) {
        Kicker("Pengingat berangkat", color = colors.onSurface)
        Spacer(Modifier.height(6.dp))
        reminders.forEach { r ->
            Row(modifier = Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.destName, style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1)
                    Text(
                        text = "Berangkat ${formatTime(r.departAtMs)} → tiba ${formatTime(r.arriveAtMs)} · perjalanan ${formatDuration((r.travelDurationS * 1000).toLong())}" +
                            if (r.bufferMin > 0) " + buffer ${r.bufferMin} mnt" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                RoundIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Batalkan pengingat ke ${r.destName}",
                    onClick = { onCancel(r) },
                    modifier = Modifier.size(40.dp),
                    containerColor = colors.surfaceContainerHigh,
                    tint = colors.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            "Estimasi durasi dari Google Routes saat pengingat dibuat.",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun AutoTrackHero(
    active: ActiveTrip?,
    now: Long,
    manualEnabled: Boolean,
    aaConnected: Boolean,
    onOpenMap: () -> Unit,
) {
    when {
        active != null && manualEnabled && aaConnected ->
            ActiveTripCard(active = active, now = now, onOpenMap = onOpenMap)
        !manualEnabled -> AutoTrackOffCard(onOpenMap = onOpenMap)
        !aaConnected -> AutoTrackWaitingCard(onOpenMap = onOpenMap)
        else -> AutoTrackIdleCard(onOpenMap = onOpenMap)
    }
}

@Composable
private fun AutoTrackWaitingCard(onOpenMap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    PaperCard(contentPadding = 20.dp, borderColor = extras.gold.copy(alpha = 0.45f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillTag(
                text = "MENUNGGU ANDROID AUTO",
                containerColor = extras.gold.copy(alpha = 0.18f),
                contentColor = colors.onSurface,
            )
            Spacer(Modifier.weight(1f))
            Icon(
                imageVector = Icons.Rounded.Route,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Auto-track siaga",
            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Lora, fontWeight = FontWeight.SemiBold),
            color = colors.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Perjalanan hanya direkam otomatis saat HP terhubung ke Android Auto. Sambungkan ke head unit, lalu Jejak mulai merekam sendiri ketika kamu bergerak dan berhenti setelah diam 15 menit.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        JejakButton(
            text = "Buka peta & cari tujuan",
            onClick = onOpenMap,
            icon = Icons.Rounded.Map,
            variant = JejakButtonVariant.Tonal,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AutoTrackOffCard(onOpenMap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    PaperCard(contentPadding = 20.dp) {
        Kicker("Auto-track")
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Auto-track dimatikan",
            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Lora, fontWeight = FontWeight.SemiBold),
            color = colors.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Tidak ada perjalanan yang direkam otomatis. Nyalakan sakelar Auto-track di bawah untuk merekam lagi saat Android Auto terhubung.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        JejakButton(
            text = "Buka peta & cari tujuan",
            onClick = onOpenMap,
            icon = Icons.Rounded.Map,
            variant = JejakButtonVariant.Tonal,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AutoTrackToggleCard(
    manualEnabled: Boolean,
    aaConnected: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    val status = when {
        !manualEnabled -> "Dimatikan manual"
        !aaConnected -> "Menunggu Android Auto terhubung"
        else -> "Aktif · Android Auto terhubung"
    }
    PaperCard(contentPadding = 14.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (manualEnabled && aaConnected) extras.tealSoft else colors.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Route,
                    contentDescription = null,
                    tint = if (manualEnabled && aaConnected) extras.teal else colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Auto-track otomatis",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                )
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = manualEnabled,
                onCheckedChange = onToggle,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Sakelar auto-track otomatis" },
            )
        }
    }
}

@Composable
private fun AutoTrackIdleCard(onOpenMap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(colors.primary, colors.secondary),
                ),
            )
            .padding(22.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillTag(
                text = "AUTO-TRACK AKTIF",
                containerColor = colors.onPrimary.copy(alpha = 0.16f),
                contentColor = colors.onPrimary,
            )
            Spacer(Modifier.weight(1f))
            Icon(
                imageVector = Icons.Rounded.Route,
                contentDescription = null,
                tint = colors.onPrimary.copy(alpha = 0.85f),
                modifier = Modifier.size(26.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = "Tinggal jalan,\nJejak mencatat sendiri",
            style = MaterialTheme.typography.headlineLarge.copy(fontFamily = Lora),
            color = colors.onPrimary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Android Auto terhubung. Perjalanan mulai sendiri saat kamu bergerak dan berhenti otomatis setelah diam 15 menit di satu lokasi — tetap jalan walau layar mati.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onPrimary.copy(alpha = 0.86f),
        )
        Spacer(Modifier.height(18.dp))
        JejakButton(
            text = "Buka peta & cari tujuan",
            onClick = onOpenMap,
            icon = Icons.Rounded.Map,
            containerColor = colors.onPrimary,
            contentColor = colors.primary,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ActiveTripCard(
    active: ActiveTrip,
    now: Long,
    onOpenMap: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    val pulse = rememberInfiniteTransition(label = "recPulse")
    val dotAlpha by pulse.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "dotAlpha",
    )
    PaperCard(
        containerColor = colors.surface,
        borderColor = extras.coral.copy(alpha = 0.5f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .alpha(dotAlpha)
                    .clip(CircleShape)
                    .background(extras.coral),
            )
            Spacer(Modifier.width(8.dp))
            Kicker("Auto-track · sedang merekam", color = extras.coral)
            Spacer(Modifier.weight(1f))
            if (active.points.isEmpty()) {
                PillTag("Mencari GPS", containerColor = colors.surfaceContainerHigh, contentColor = colors.onSurfaceVariant)
            } else {
                PillTag("GPS aktif", containerColor = extras.tealSoft, contentColor = extras.teal)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = active.destinationName?.let { "Menuju $it" } ?: "Perjalanan terdeteksi",
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = formatClock((now - active.startedAt).coerceAtLeast(0L)),
            style = MaterialTheme.typography.displayMedium.copy(fontFamily = Lora, fontWeight = FontWeight.SemiBold),
            color = colors.onSurface,
        )
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatBlock(
                value = formatDistance(active.distanceM),
                label = "Jarak",
                icon = Icons.Rounded.Straighten,
                modifier = Modifier.weight(1f),
                valueColor = colors.primary,
            )
            StatBlock(
                value = formatSpeed(active.currentSpeedKmh),
                label = "Kecepatan sekarang",
                icon = Icons.Rounded.Speed,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatBlock(
                value = formatSpeed(active.maxSpeedKmh),
                label = "Kecepatan maks",
                icon = Icons.Rounded.Speed,
                modifier = Modifier.weight(1f),
            )
            StatBlock(
                value = formatSpeed(active.avgSpeedKmh),
                label = "Rata-rata",
                icon = Icons.Rounded.Timer,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Berhenti otomatis setelah diam 15 menit. Kamu tidak perlu menekan tombol apa pun.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        JejakButton(
            text = "Buka peta",
            onClick = onOpenMap,
            icon = Icons.Rounded.Map,
            variant = JejakButtonVariant.Tonal,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun LocationCard(
    hasPermission: Boolean,
    needsBackground: Boolean,
    onAskBackground: () -> Unit,
    servicesEnabled: Boolean,
    place: String?,
    fix: app.jejak.data.LocationFix?,
    now: Long,
    askedOnce: Boolean,
    onAsk: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    PaperCard(contentPadding = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Kicker("Lokasi kamu")
            Spacer(Modifier.weight(1f))
            when {
                !hasPermission -> PillTag("Izin belum aktif", containerColor = colors.surfaceContainerHigh, contentColor = colors.onSurfaceVariant)
                !servicesEnabled -> PillTag("GPS mati", containerColor = extras.coralSoft, contentColor = extras.coral)
                fix != null -> PillTag("GPS aktif", containerColor = extras.tealSoft, contentColor = extras.teal)
                else -> PillTag("Mencari…", containerColor = colors.surfaceContainerHigh, contentColor = colors.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(10.dp))
        when {
            !hasPermission -> {
                Text("Izinkan Jejak membaca lokasimu", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Untuk titik awal di peta, nama tempat, rute, dan titik start perjalanan. Koordinat dikirim ke layanan Google Maps hanya untuk nama tempat & rute.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    JejakButton(
                        text = "Izinkan lokasi",
                        onClick = onAsk,
                        icon = Icons.Rounded.MyLocation,
                        modifier = Modifier.weight(1f),
                    )
                    if (askedOnce) {
                        JejakButton(
                            text = "Pengaturan",
                            onClick = onOpenAppSettings,
                            variant = JejakButtonVariant.Outline,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            !servicesEnabled -> {
                Text("Lokasi HP sedang dimatikan", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Nyalakan lokasi (GPS) agar Jejak bisa menampilkan posisimu dan merekam perjalanan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                JejakButton(
                    text = "Aktifkan lokasi",
                    onClick = onOpenLocationSettings,
                    icon = Icons.Rounded.MyLocation,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            else -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        if (place != null) {
                            Text(
                                text = place,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text(
                                text = if (fix != null) "Mencari nama tempat…" else "Mencari sinyal lokasi…",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        if (fix != null) {
                            Text(
                                text = "${formatCoords(fix.lat, fix.lon)} · akurasi ± ${fix.accuracyM.toInt().coerceAtLeast(1)} m · ${formatAge(fix.timeMs, now)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                text = "Menunggu fix GPS asli dari perangkatmu.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    if (fix == null) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = colors.primary,
                        )
                    } else {
                        RoundIconButton(
                            icon = Icons.Rounded.MyLocation,
                            contentDescription = "Perbarui lokasi",
                            onClick = onRefresh,
                        )
                    }
                }
                if (needsBackground) {
                    Spacer(Modifier.height(14.dp))
                    Text("Lokasi bisa berhenti saat HP terkunci", style = MaterialTheme.typography.titleSmall, color = extras.coral)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Pilih \"Izinkan sepanjang waktu\" supaya peta Jejak di Android Auto dan auto-track tetap jalan walau layar HP dimatikan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    JejakButton(
                        text = "Izinkan sepanjang waktu",
                        onClick = onAskBackground,
                        icon = Icons.Rounded.MyLocation,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    // Android stops offering the permission page after it was declined; app settings always work.
                    JejakButton(
                        text = "Buka pengaturan izin",
                        onClick = onOpenAppSettings,
                        variant = JejakButtonVariant.Outline,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun TodayCard(
    distanceM: Double,
    fuelRp: Long,
    hasElectric: Boolean = false,
    flazzCard: FlazzCard?,
    tripCount: Int,
    onOpenMoney: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    PaperCard(onClick = onOpenMoney, contentPadding = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Kicker("Hari ini")
            Spacer(Modifier.weight(1f))
            Text(
                text = if (tripCount == 0) "Belum ada perjalanan" else "$tripCount perjalanan",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatBlock(
                value = formatDistance(distanceM),
                label = "Jarak",
                modifier = Modifier.weight(1f),
                valueColor = colors.primary,
            )
            StatBlock(
                value = formatRp(fuelRp),
                label = if (hasElectric) "Bensin + listrik" else "Bensin",
                modifier = Modifier.weight(1.25f),
                valueColor = extras.coral,
                icon = if (hasElectric) Icons.Rounded.EvStation else Icons.Rounded.LocalGasStation,
            )
            StatBlock(
                value = if (flazzCard?.hasBalance == true) formatRp(flazzCard.balanceRp) else "—",
                label = if (flazzCard?.named == true) "Flazz ${flazzCard.label}" else "Saldo Flazz",
                modifier = Modifier.weight(1.25f),
                valueColor = if (flazzCard?.hasBalance == true && flazzCard.balanceRp < 0) extras.coral else colors.onSurface,
                icon = Icons.Rounded.CreditCard,
            )
        }
    }
}

@Composable
private fun WeekChartCard(
    stats: List<app.jejak.data.DayStat>,
    maxMeters: Double,
    totalMeters: Double,
    tripCount: Int,
) {
    val colors = MaterialTheme.colorScheme
    PaperCard(contentPadding = 18.dp) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Kicker("7 hari terakhir")
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Jarak tempuhmu",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.onSurface,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatDistance(totalMeters),
                    style = MaterialTheme.typography.headlineMedium.copy(fontFamily = Lora),
                    color = colors.primary,
                )
                Text(
                    text = "$tripCount perjalanan",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Bottom,
        ) {
            stats.forEachIndexed { index, day ->
                AnimatedBar(
                    fraction = if (maxMeters > 0.0) (day.distanceM / maxMeters).toFloat() else 0f,
                    label = if (index == stats.lastIndex) "Hari ini" else dayShortLabel(day.date),
                    color = colors.primary,
                    highlighted = index == stats.lastIndex,
                )
            }
        }
        if (maxMeters <= 0.0) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Belum ada perjalanan dalam 7 hari terakhir. Jejak akan mencatatnya otomatis begitu kamu bergerak.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun Context.openAppSettings() {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun Context.openLocationSettings() {
    runCatching {
        startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

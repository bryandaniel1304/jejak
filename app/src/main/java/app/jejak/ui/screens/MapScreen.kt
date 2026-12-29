package app.jejak.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.RoundaboutLeft
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Straight
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Toll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.Toast
import java.util.UUID
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.Circle
import com.google.android.gms.maps.model.CircleOptions
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import app.jejak.R
import app.jejak.data.LatLon
import app.jejak.data.DeparturePlanner
import app.jejak.data.DepartureReminder
import app.jejak.data.LocationFix
import app.jejak.data.NavigationEngine
import app.jejak.data.NavigationProgress
import app.jejak.data.NavigationUiState
import app.jejak.data.PlaceResult
import app.jejak.data.RouteInfo
import app.jejak.data.TollEngine
import app.jejak.data.TollRateSource
import app.jejak.data.TollSegment
import app.jejak.data.TrackPoint
import app.jejak.data.Traffic
import app.jejak.data.TrafficSegment
import app.jejak.data.bearingDegrees
import app.jejak.data.compassDirection
import app.jejak.data.formatAge
import app.jejak.data.formatClock
import app.jejak.data.formatCoords
import app.jejak.data.formatDistance
import app.jejak.data.formatDuration
import app.jejak.data.formatRp
import app.jejak.service.DepartureStore
import app.jejak.data.formatSpeed
import app.jejak.data.formatTime
import app.jejak.data.haversineM
import app.jejak.ui.components.JejakButton
import app.jejak.ui.components.JejakButtonVariant
import app.jejak.ui.components.JejakDivider
import app.jejak.ui.components.JejakTextField
import app.jejak.ui.components.Kicker
import app.jejak.ui.components.PaperCard
import app.jejak.ui.components.RoundIconButton
import app.jejak.ui.components.rememberNow
import app.jejak.ui.theme.LocalJejakColors
import app.jejak.ui.theme.Lora
import app.jejak.viewmodel.JejakViewModel
import app.jejak.viewmodel.RouteUiState
import app.jejak.viewmodel.SearchUiState
import kotlinx.coroutines.delay
import kotlin.math.max

private const val OWNER_MAP = "map"
private const val PREFS = "jejak_prefs"
private const val KEY_LOCATION_ASKED = "location_prompted"
private const val KEY_SATELLITE = "map_satellite"
private const val MAPS_URL = "https://www.google.com/maps"

@Composable
fun MapScreen(
    vm: JejakViewModel,
    bottomInset: Dp,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current

    val fix by vm.location.fix.collectAsStateWithLifecycle()
    val place by vm.location.place.collectAsStateWithLifecycle()
    val servicesEnabled by vm.location.servicesEnabled.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val route by vm.route.collectAsStateWithLifecycle()
    val picked by vm.picked.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    val carProfile by vm.profile.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val nav by vm.navigation.collectAsStateWithLifecycle()
    val now by rememberNow()

    var hasPermission by remember { mutableStateOf(vm.location.hasPermission()) }
    var centeredOnce by remember { mutableStateOf(false) }
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var satellite by remember { mutableStateOf(prefs.getBoolean(KEY_SATELLITE, false)) }
    // Auto-follow stays on until the user pans/zooms manually; recenter turns it back on.
    var followUser by remember { mutableStateOf(true) }
    var userMovedMap by remember { mutableStateOf(false) }
    var navCenteredFor by remember { mutableStateOf<Long?>(null) }
    var reminderFor by remember { mutableStateOf<Pair<PlaceResult, RouteInfo>?>(null) }
    // Compass: face-up (heading follows travel direction) vs head-north (utara di atas).
    var headingUp by remember { mutableStateOf(true) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hasPermission = vm.location.hasPermission()
        vm.location.refreshNow()
    }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    fun askLocation() {
        prefs.edit().putBoolean(KEY_LOCATION_ASKED, true).apply()
        permissionLauncher.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
        )
    }

    fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val paint = MapPaint(
        user = extras.mapUser.toArgb(),
        route = extras.mapRoute.toArgb(),
        dest = extras.mapDest.toArgb(),
        start = extras.mapStart.toArgb(),
        track = extras.coral.toArgb(),
        casing = colors.surface.toArgb(),
        accuracyFill = extras.mapUser.copy(alpha = 0.14f).toArgb(),
        accuracyStroke = extras.mapUser.copy(alpha = 0.45f).toArgb(),
        traveled = colors.onSurfaceVariant.copy(alpha = 0.55f).toArgb(),
        alt = Color(0xFF7C8A9E).toArgb(),
        trafficSlow = Color(0xFFF59E0B).toArgb(),
        trafficJam = Color(0xFFDC2626).toArgb(),
        tollBg = extras.coral.toArgb(),
        tollFg = Color.White.toArgb(),
    )
    var googleMap by remember { mutableStateOf<GoogleMap?>(null) }
    var overlays by remember { mutableStateOf<GoogleMapOverlays?>(null) }

    val currentOnTap by rememberUpdatedState {
        keyboard?.hide()
        vm.clearSearch()
    }
    val currentOnLongPress by rememberUpdatedState<(Double, Double) -> Unit> { lat, lon ->
        keyboard?.hide()
        vm.pickPoint(lat, lon)
    }

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            getMapAsync { map ->
                map.uiSettings.isCompassEnabled = false
                map.uiSettings.isMyLocationButtonEnabled = false
                map.uiSettings.isZoomControlsEnabled = false
                map.uiSettings.isMapToolbarEnabled = false
                map.uiSettings.isRotateGesturesEnabled = true
                map.uiSettings.isTiltGesturesEnabled = true
                map.isTrafficEnabled = true
                map.mapType = if (satellite) GoogleMap.MAP_TYPE_HYBRID else GoogleMap.MAP_TYPE_NORMAL
                map.setOnCameraMoveStartedListener { reason ->
                    if (reason == GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE) {
                        followUser = false
                        userMovedMap = true
                    }
                }
                map.setOnMapClickListener { currentOnTap() }
                map.setOnMapLongClickListener { point -> currentOnLongPress(point.latitude, point.longitude) }
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(-2.5, 118.0), 5f))
                overlays = GoogleMapOverlays(map, context, paint)
                googleMap = map
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    mapView.onResume()
                    hasPermission = vm.location.hasPermission()
                    vm.location.acquire(OWNER_MAP)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    mapView.onPause()
                    vm.location.release(OWNER_MAP)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            mapView.onResume()
            vm.location.acquire(OWNER_MAP)
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.location.release(OWNER_MAP)
            mapView.onPause()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(googleMap, satellite) {
        val mapType = if (satellite) GoogleMap.MAP_TYPE_HYBRID else GoogleMap.MAP_TYPE_NORMAL
        googleMap?.mapType = mapType
        prefs.edit().putBoolean(KEY_SATELLITE, satellite).apply()
    }

    val plannedToll = remember(route.info, carProfile.tollRatePerKmRp) {
        TollEngine.analyze(route.info, carProfile.tollRatePerKmRp)
    }
    LaunchedEffect(
        googleMap,
        overlays,
        fix,
        picked,
        route.info,
        route.from,
        route.alternatives,
        route.selectedIndex,
        carProfile.tollRatePerKmRp,
        active?.points?.size,
        nav?.route,
        nav?.destination,
        nav?.progress?.traveledM,
        nav?.progress?.arrived,
        nav?.progress?.bearingDeg,
    ) {
        val ov = overlays ?: return@LaunchedEffect
        val navNow = nav
        val toll = navNow?.tollRoute ?: plannedToll
        val tollSegments = if (navNow != null) {
            toll.remainingSegments(navNow.progress?.traveledM ?: 0.0, navNow.paidTollKeys)
        } else {
            toll.segments
        }
        ov.render(
            fix = fix,
            destination = navNow?.destination ?: picked,
            route = navNow?.route ?: route.info,
            routeFrom = if (navNow != null) null else route.from,
            track = if (navNow != null) emptyList() else active?.points.orEmpty(),
            navigation = navNow != null,
            traveledM = navNow?.progress?.traveledM,
            snapped = navNow?.progress?.snapped,
            snapCar = navNow?.progress?.let { NavigationEngine.snapsToRoute(it) } == true,
            bearingDeg = navNow?.progress?.bearingDeg?.toFloat(),
            alternatives = if (navNow == null && route.info != null) {
                route.alternatives.filterIndexed { i, _ -> i != route.selectedIndex }
            } else emptyList(),
            tollSegments = tollSegments,
        )
    }

    // Local "Flazz sync" feedback: every toll the gate meter deducts pops a confirmation toast,
    // with or without guidance.
    LaunchedEffect(Unit) {
        vm.tollEvents.collect { event ->
            Toast.makeText(
                context,
                "Tap Flazz · ${event.roadName} · −${formatRp(event.amountRp)} · ${event.cardText}",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    LaunchedEffect(overlays, route.info, nav != null) {
        val ov = overlays ?: return@LaunchedEffect
        if (nav == null && route.info != null) {
            // Keep the route above the compact sheet by padding the camera viewport.
            ov.fitRoute(route.info!!.points)
        } else {
            ov.resetPadding()
        }
    }

    LaunchedEffect(overlays, picked) {
        val p = picked ?: return@LaunchedEffect
        if (nav == null) overlays?.centerOn(p.lat, p.lon, 15.0)
    }

    LaunchedEffect(overlays, fix?.timeMs, userMovedMap) {
        val f = fix ?: return@LaunchedEffect
        // First fix only centers the map if the user has not already panned/zoomed out.
        if (!centeredOnce && !userMovedMap && nav == null) {
            centeredOnce = true
            overlays?.centerOn(f.lat, f.lon, 15.5)
        }
    }

    // Once per navigation session: zoom in, face-up heading and lock camera onto the car.
    LaunchedEffect(overlays, nav?.startedAt, fix?.timeMs) {
        val ns = nav ?: return@LaunchedEffect
        val ov = overlays ?: return@LaunchedEffect
        val f = fix ?: return@LaunchedEffect
        if (navCenteredFor != ns.startedAt) {
            navCenteredFor = ns.startedAt
            followUser = true
            userMovedMap = false
            headingUp = true
            val bearing = ns.progress?.bearingDeg?.toFloat() ?: 0f
            ov.jumpTo(f.lat, f.lon, 17.2, bearingDeg = bearing, tilt = 45f)
        }
    }

    // Navigation camera: follow the real GPS fix while following is on. Zoom level
    // is never forced back in, so zooming out stays zoomed out. Heading-up applies
    // the compass mode (face-up = road bearing + 3D tilt, north-up = bearing 0).
    LaunchedEffect(
        overlays,
        nav != null,
        nav?.startedAt,
        fix?.timeMs,
        nav?.progress?.bearingDeg,
        nav?.progress?.arrived,
        followUser,
        headingUp,
    ) {
        val ns = nav ?: return@LaunchedEffect
        val ov = overlays ?: return@LaunchedEffect
        if (!followUser) return@LaunchedEffect
        val at = NavigationEngine.displayPosition(ns.progress, fix?.point) ?: return@LaunchedEffect
        val lat = at.lat
        val lon = at.lon
        val active = headingUp && ns.progress?.arrived != true
        ov.follow(
            lat = lat,
            lon = lon,
            bearingDeg = if (active) ns.progress?.bearingDeg?.toFloat() ?: 0f else 0f,
            tilt = if (active) 45f else 0f,
        )
    }

    LaunchedEffect(nav == null) {
        if (nav == null) {
            followUser = true
            navCenteredFor = null
            headingUp = true
            overlays?.setOrientation(0f, 0f)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize(),
        )

        // Top: search + results (hidden while navigating)
        if (nav == null) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 10.dp),
            ) {
                SearchBar(
                    state = search,
                    onChange = vm::onSearchQueryChange,
                    onClear = {
                        vm.clearSearch()
                        keyboard?.hide()
                    },
                )
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "© Google Maps",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.surface.copy(alpha = 0.86f))
                            .clickable { context.openUrl(MAPS_URL) }
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                    if (place != null && fix != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = place.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.surface.copy(alpha = 0.86f))
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }
                AnimatedVisibility(
                    visible = search.searched || search.loading,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    SearchResults(
                        state = search,
                        fix = fix,
                        onPick = { place ->
                            keyboard?.hide()
                            vm.pickPlace(place)
                        },
                    )
                }
            }
        }

        val navState = nav
        if (navState != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 10.dp),
            ) {
                NavBanner(
                    nav = navState,
                    onRetryReroute = { vm.retryReroute() },
                )
            }
        }

        // Right: map controls
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RoundIconButton(
                icon = Icons.Rounded.MyLocation,
                contentDescription = "Pusatkan ke lokasiku",
                onClick = {
                    val f = fix
                    if (f != null) {
                        followUser = true
                        userMovedMap = false
                        if (nav != null) {
                            val active = headingUp && nav?.progress?.arrived != true
                            overlays?.centerOn(
                                f.lat, f.lon, 17.2,
                                bearingDeg = if (active) nav?.progress?.bearingDeg?.toFloat() ?: 0f else 0f,
                                tilt = if (active) 45f else 0f,
                            )
                        } else {
                            overlays?.centerOn(f.lat, f.lon, 16.0)
                        }
                    } else {
                        askLocation()
                    }
                },
            )
            RoundIconButton(
                icon = Icons.Rounded.Add,
                contentDescription = "Perbesar peta",
                onClick = {
                    followUser = false
                    userMovedMap = true
                    googleMap?.animateCamera(CameraUpdateFactory.zoomIn())
                },
            )
            RoundIconButton(
                icon = Icons.Rounded.Remove,
                contentDescription = "Perkecil peta",
                onClick = {
                    followUser = false
                    userMovedMap = true
                    googleMap?.animateCamera(CameraUpdateFactory.zoomOut())
                },
            )
            RoundIconButton(
                icon = Icons.Rounded.Explore,
                contentDescription = when {
                    nav == null -> "Kembalikan peta ke utara"
                    headingUp -> "Tampilan utara (head north)"
                    else -> "Tampilan mengikuti arah (face up)"
                },
                onClick = {
                    val ns = nav
                    if (ns != null) {
                        headingUp = !headingUp
                        val on = headingUp
                        val active = on && ns.progress?.arrived != true
                        val bearing = if (active) ns.progress?.bearingDeg?.toFloat() ?: 0f else 0f
                        val tilt = if (active) 45f else 0f
                        if (on) {
                            followUser = true
                            val at = NavigationEngine.displayPosition(ns.progress, fix?.point)
                            val lat = at?.lat
                            val lon = at?.lon
                            if (lat != null && lon != null) overlays?.follow(lat, lon, bearing, tilt)
                            else overlays?.setOrientation(bearing, tilt)
                        } else {
                            overlays?.setOrientation(bearing, tilt)
                        }
                    } else {
                        overlays?.setOrientation(0f, 0f)
                    }
                },
            )
            RoundIconButton(
                icon = Icons.Rounded.Layers,
                contentDescription = if (satellite) "Ganti ke tampilan peta" else "Ganti ke tampilan satelit",
                onClick = { satellite = !satellite },
            )
        }

        // Bottom: auto-track HUD / navigation panel, permission card, place/route sheets
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp)
                .padding(bottom = bottomInset + 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (nav == null) {
                if (!hasPermission) {
                    MapNoticeCard(
                        icon = Icons.Rounded.LocationOff,
                        title = "Lokasi belum aktif",
                        message = "Izinkan akses lokasi supaya peta bisa menunjukkan posisimu, jarak, dan rute yang benar.",
                        primaryText = "Izinkan lokasi",
                        onPrimary = { askLocation() },
                        secondaryText = if (prefs.getBoolean(KEY_LOCATION_ASKED, false)) "Pengaturan" else null,
                        onSecondary = { context.openAppSettings() },
                    )
                } else if (!servicesEnabled) {
                    MapNoticeCard(
                        icon = Icons.Rounded.LocationOff,
                        title = "GPS HP dimatikan",
                        message = "Nyalakan lokasi perangkat agar Jejak bisa membaca posisi aslimu.",
                        primaryText = "Buka pengaturan lokasi",
                        onPrimary = { context.openLocationSettings() },
                    )
                }

                AnimatedVisibility(
                    visible = active != null,
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    val trip = active
                    if (trip != null) {
                        RecordingBar(
                            durationMs = (now - trip.startedAt).coerceAtLeast(0L),
                            distanceM = trip.distanceM,
                            speedKmh = trip.currentSpeedKmh,
                            destination = trip.destinationName,
                        )
                    }
                }

                AnimatedVisibility(
                    visible = picked != null && route.info == null && !route.loading && route.error == null,
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    val p = picked
                    if (p != null) {
                        PlaceSheet(
                            place = p,
                            fix = fix,
                            onRoute = {
                                requestNotificationsIfNeeded()
                                vm.planRoute(p)
                            },
                            onClose = { vm.clearPicked() },
                        )
                    }
                }

                AnimatedVisibility(
                    visible = route.loading || route.info != null || route.error != null,
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    val routeDest = route.destination
                    val favMatch = if (routeDest != null) {
                        favorites.firstOrNull {
                            haversineM(LatLon(it.lat, it.lon), LatLon(routeDest.lat, routeDest.lon)) < 80.0
                        }
                    } else null
                    RouteSheet(
                        state = route,
                        tollRatePerKmRp = carProfile.tollRatePerKmRp,
                        isFavorite = favMatch != null,
                        onToggleFavorite = {
                            if (routeDest != null) {
                                if (favMatch != null) vm.removeFavorite(favMatch.id) else vm.addFavorite(routeDest)
                            }
                        },
                        onStart = { dest ->
                            requestNotificationsIfNeeded()
                            vm.startNavigation(dest)
                        },
                        onSelectRoute = { index -> vm.selectRoute(index) },
                        onSetReminder = { dest, info -> reminderFor = dest to info },
                        onRetry = { vm.retryRoute() },
                        onClose = {
                            vm.clearPicked()
                        },
                    )
                }

                if (picked == null && route.info == null && !route.loading && route.error == null) {
                    Text(
                        text = "Cari tempat atau ketuk lama peta untuk memilih tujuan",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 2.dp),
                    )
                }
            } else {
                val ns = nav
                if (ns != null) {
                    NavBottomBar(
                        nav = ns,
                        now = now,
                        onFinish = { vm.finishNavigation() },
                    )
                }
            }
        }
    }

    val reminderTarget = reminderFor
    if (reminderTarget != null) {
        DepartureReminderDialog(
            dest = reminderTarget.first,
            routeInfo = reminderTarget.second,
            onDismiss = { reminderFor = null },
            onSaved = { reminderFor = null },
        )
    }

    // First visit with permission already granted: ask once if never asked anywhere.
    LaunchedEffect(Unit) {
        if (!vm.location.hasPermission() && !prefs.getBoolean(KEY_LOCATION_ASKED, false)) {
            askLocation()
        }
    }
}

@Composable
private fun SearchBar(
    state: SearchUiState,
    onChange: (String) -> Unit,
    onClear: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(10.dp, shape, clip = false)
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, colors.outlineVariant, shape)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = state.query,
            onValueChange = onChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 15.dp),
            decorationBox = { inner ->
                Box {
                    if (state.query.isEmpty()) {
                        Text(
                            text = "Cari tempat, jalan, atau alamat…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    inner()
                }
            },
        )
        if (state.loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = colors.primary,
            )
        } else if (state.query.isNotEmpty()) {
            RoundIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = "Hapus pencarian",
                onClick = onClear,
                modifier = Modifier.size(40.dp),
                containerColor = Color.Transparent,
                borderColor = Color.Transparent,
            )
        }
    }
}

@Composable
private fun SearchResults(
    state: SearchUiState,
    fix: LocationFix?,
    onPick: (PlaceResult) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Spacer(Modifier.height(8.dp))
    PaperCard(contentPadding = 6.dp, containerColor = colors.surface) {
        when {
            state.loading -> Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.primary)
                Spacer(Modifier.width(10.dp))
                Text("Mencari di Google Maps…", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            state.error != null -> Text(
                text = state.error,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
            state.results.isEmpty() -> Text(
                text = "Ketik minimal 2 huruf untuk mencari tempat.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
            else -> Column(
                modifier = Modifier
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                state.results.forEach { place ->
                    val distance = fix?.let {
                        haversineM(it.point, LatLon(place.lat, place.lon))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onPick(place) }
                            .padding(horizontal = 10.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(colors.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Place,
                                contentDescription = null,
                                tint = colors.onSecondaryContainer,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = place.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (place.detail.isNotBlank()) {
                                Text(
                                    text = place.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (distance != null) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = formatDistance(distance),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MapNoticeCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    message: String,
    primaryText: String,
    onPrimary: () -> Unit,
    secondaryText: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    PaperCard(
        modifier = Modifier.shadow(14.dp, RoundedCornerShape(26.dp), clip = false),
        contentPadding = 16.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = colors.onSecondaryContainer, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                Text(message, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            JejakButton(
                text = primaryText,
                onClick = onPrimary,
                modifier = Modifier.weight(1f),
            )
            if (secondaryText != null && onSecondary != null) {
                JejakButton(
                    text = secondaryText,
                    onClick = onSecondary,
                    variant = JejakButtonVariant.Outline,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PlaceSheet(
    place: PlaceResult,
    fix: LocationFix?,
    onRoute: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    val shape = RoundedCornerShape(26.dp)
    PaperCard(
        modifier = Modifier.shadow(18.dp, shape, clip = false),
        contentPadding = 18.dp,
    ) {
        Kicker("Titik tujuan")
        Spacer(Modifier.height(4.dp))
        Text(
            text = place.name,
            style = MaterialTheme.typography.headlineSmall,
            color = colors.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (place.detail.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = place.detail,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val distanceLine = fix?.let {
            val d = haversineM(it.point, LatLon(place.lat, place.lon))
            val dir = compassDirection(bearingDegrees(it.point, LatLon(place.lat, place.lon)))
            "± ${formatDistance(d)} ke arah $dir dari lokasimu"
        }
        if (distanceLine != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = distanceLine,
                style = MaterialTheme.typography.bodyMedium,
                color = extras.teal,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = formatCoords(place.lat, place.lon),
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            JejakButton(
                text = "Rute ke sini",
                onClick = onRoute,
                icon = Icons.Rounded.Navigation,
                modifier = Modifier.weight(1.2f),
            )
            JejakButton(
                text = "Tutup",
                onClick = onClose,
                variant = JejakButtonVariant.Outline,
                modifier = Modifier.weight(0.8f),
            )
        }
    }
}

@Composable
private fun RouteSheet(
    state: RouteUiState,
    tollRatePerKmRp: Long,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onSetReminder: (PlaceResult, RouteInfo) -> Unit,
    onStart: (PlaceResult) -> Unit,
    onSelectRoute: (Int) -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    val shape = RoundedCornerShape(26.dp)
    // Detailed steps live in a collapsible dropdown so the map stays clearly visible while choosing a route.
    var showSteps by rememberSaveable(state.destination?.name) { mutableStateOf(false) }
    PaperCard(
        modifier = Modifier.shadow(18.dp, shape, clip = false),
        contentPadding = 16.dp,
    ) {
        when {
            state.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp, color = colors.primary)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Menghitung rute…", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                    Text(
                        "Mengambil rute & langkah belokan dari Google Routes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            state.error != null -> {
                Kicker("Rute gagal", color = extras.coral)
                Spacer(Modifier.height(6.dp))
                Text(state.error, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JejakButton("Coba lagi", onClick = onRetry, modifier = Modifier.weight(1f))
                    JejakButton(
                        text = "Tutup",
                        onClick = onClose,
                        variant = JejakButtonVariant.Outline,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            state.info != null && state.destination != null -> {
                val info = state.info
                val dest = state.destination
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Kicker("Rute berkendara")
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = dest.name,
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    RoundIconButton(
                        icon = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = if (isFavorite) "Hapus dari favorit" else "Simpan ke favorit",
                        onClick = onToggleFavorite,
                        containerColor = if (isFavorite) extras.gold.copy(alpha = 0.18f) else colors.surfaceContainerHigh,
                        tint = if (isFavorite) extras.gold else colors.onSurfaceVariant,
                        borderColor = extras.gold.copy(alpha = 0.45f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = formatDistance(info.distanceM),
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = Lora),
                            color = colors.primary,
                        )
                        Text(
                            text = "± ${formatDuration((info.durationS * 1000).toLong())}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                if (state.alternatives.size > 1) {
                    Spacer(Modifier.height(10.dp))
                    Text("Pilih rute", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    Spacer(Modifier.height(5.dp))
                    val fastestIndex = state.alternatives.indices.minByOrNull { state.alternatives[it].durationS } ?: 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.alternatives.forEachIndexed { index, option ->
                            val selected = index == state.selectedIndex
                            val optionToll = remember(option, tollRatePerKmRp) { TollEngine.analyze(option, tollRatePerKmRp) }
                            val optionShape = RoundedCornerShape(14.dp)
                            val container = if (selected) colors.primaryContainer else colors.surfaceContainerHigh
                            val content = if (selected) colors.onPrimaryContainer else colors.onSurface
                            Column(
                                modifier = Modifier
                                    .clip(optionShape)
                                    .background(container)
                                    .border(1.5.dp, if (selected) colors.primary else Color.Transparent, optionShape)
                                    .clickable { onSelectRoute(index) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = if (index == fastestIndex) "Tercepat" else "Alternatif ${if (index > fastestIndex) index else index + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = content.copy(alpha = 0.8f),
                                )
                                Text(
                                    text = "${formatDuration((option.durationS * 1000).toLong())} · ${formatDistance(option.distanceM)}" +
                                        if (optionToll.usesToll) " · Tol ${formatRp(optionToll.totalRp)}" else "",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = content,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                val tollRoute = remember(info, tollRatePerKmRp) {
                    TollEngine.analyze(info, tollRatePerKmRp)
                }
                val tollDistM = if (info.tollDistanceM > 0.0) {
                    info.tollDistanceM
                } else {
                    tollRoute.segments.sumOf { it.distanceM }
                }
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        imageVector = Icons.Rounded.Toll,
                        contentDescription = null,
                        tint = if (tollRoute.usesToll) extras.coral else colors.onSurfaceVariant,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (tollRoute.usesToll) {
                                "Lewat jalan tol · " +
                                    (if (tollDistM >= 1_000.0) "± ${formatDistance(tollDistM)} · " else "") +
                                    formatRp(tollRoute.totalRp)
                            } else {
                                "Tidak lewat jalan tol"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (tollRoute.usesToll) {
                                if (tollRoute.segments.all { it.source == TollRateSource.GATE }) {
                                    "Tarif resmi BPJT Gol I · saldo Flazz otomatis berkurang saat tap di gerbang"
                                } else {
                                    "Tarif Gol I · saldo Flazz otomatis berkurang saat tap di gerbang"
                                }
                            } else {
                                "Rute bebas tol"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (tollRoute.usesToll) extras.coral else colors.onSurfaceVariant,
                        )
                        if (tollRoute.usesToll) {
                            Spacer(Modifier.height(6.dp))
                            tollRoute.segments.forEach { segment ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = segment.roadName,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.onSurface,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = (segment.gateName ?: formatDistance(segment.distanceM)) + " · " +
                                            (if (segment.isEstimate) "± " else "") + formatRp(segment.rateRp),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = extras.coral,
                                    )
                                }
                            }
                            if (tollRoute.hasEstimate) {
                                Text(
                                    text = if (tollRatePerKmRp > 0L) {
                                        "± estimasi · tarif rata-rata ${formatRp(tollRatePerKmRp)}/km dari Profil"
                                    } else {
                                        "± estimasi · tarif default Rp 1.000/km (atur di Profil untuk lebih akurat)"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (info.traffic.any { it.speed == Traffic.SLOW || it.speed == Traffic.JAM }) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TrafficLegendDot(colors.primary)
                        Text(" Lancar  ", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        TrafficLegendDot(extras.gold)
                        Text(" Padat  ", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        TrafficLegendDot(extras.coral)
                        Text(" Macet", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showSteps = !showSteps }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Route,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (showSteps) "Sembunyikan detail rute" else "Detail rute (${info.steps.size} langkah)",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (showSteps) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (showSteps) "Tutup detail rute" else "Buka detail rute",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    TextButton(onClick = onClose) {
                        Text("Tutup", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    }
                }
                AnimatedVisibility(visible = showSteps, enter = fadeIn(), exit = fadeOut()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 190.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 4.dp),
                    ) {
                        info.steps.forEachIndexed { index, step ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(if (index == 0) colors.secondaryContainer else colors.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = maneuverIcon(step.type, step.modifier),
                                        contentDescription = null,
                                        tint = if (index == 0) colors.onSecondaryContainer else colors.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = step.instruction,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = formatDistance(step.distanceM),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                JejakButton(
                    text = "Mulai navigasi",
                    onClick = { onStart(dest) },
                    icon = Icons.Rounded.Navigation,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                JejakButton(
                    text = "Pengingat berangkat",
                    onClick = { onSetReminder(dest, info) },
                    icon = Icons.Rounded.Notifications,
                    variant = JejakButtonVariant.Tonal,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun RecordingBar(
    durationMs: Long,
    distanceM: Double,
    speedKmh: Double,
    destination: String?,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    val pulse = rememberInfiniteTransition(label = "mapPulse")
    val dotAlpha by pulse.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "dot",
    )
    val shape = RoundedCornerShape(24.dp)
    PaperCard(
        modifier = Modifier.shadow(16.dp, shape, clip = false),
        contentPadding = 14.dp,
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
            Column(Modifier.weight(1f)) {
                Text(
                    text = "AUTO-TRACK · ${formatClock(durationMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = extras.coral,
                    maxLines = 1,
                )
                Text(
                    text = buildString {
                        append(formatDistance(distanceM))
                        append(" · ")
                        append(formatSpeed(speedKmh))
                        if (!destination.isNullOrBlank()) append(" · menuju $destination")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Icon(
                imageVector = Icons.Rounded.Route,
                contentDescription = "Perjalanan direkam otomatis",
                tint = extras.coral,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

// ------------------------------------------------------------------ navigation HUD

private fun maneuverIcon(type: String?, modifier: String?): androidx.compose.ui.graphics.vector.ImageVector {
    val mod = modifier.orEmpty()
    return when (type) {
        "arrive" -> Icons.Rounded.Flag
        "roundabout", "rotary", "exit roundabout", "exit rotary" -> Icons.Rounded.RoundaboutLeft
        "merge" -> Icons.Rounded.Merge
        "uturn" -> Icons.Rounded.UTurnLeft
        "turn", "new name", "continue", "end of road", "fork", "ramp", "on ramp", "off ramp" -> when {
            mod.contains("left") -> Icons.Rounded.TurnLeft
            mod.contains("right") -> Icons.Rounded.TurnRight
            mod.contains("uturn") -> Icons.Rounded.UTurnLeft
            else -> Icons.Rounded.Straight
        }
        "depart" -> Icons.Rounded.Navigation
        else -> Icons.Rounded.Straight
    }
}

@Composable
private fun TrafficLegendDot(color: Color) {
    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
private fun NavBanner(
    nav: NavigationUiState,
    onRetryReroute: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    val p = nav.progress
    val arrived = p?.arrived == true
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(18.dp, shape, clip = false)
            .clip(shape)
            .background(colors.primary)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(colors.onPrimary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                if (nav.rerouting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp,
                        color = colors.onPrimary,
                    )
                } else {
                    Icon(
                        imageVector = maneuverIcon(if (arrived) "arrive" else p?.nextType, p?.nextModifier),
                        contentDescription = null,
                        tint = colors.onPrimary,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                when {
                    nav.rerouting -> {
                        Text(
                            text = "Menghitung rute baru…",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Posisimu di luar rute",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onPrimary.copy(alpha = 0.85f),
                        )
                    }
                    arrived -> {
                        Text(
                            text = "Tiba di tujuan",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onPrimary,
                        )
                        Text(
                            text = nav.destination.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onPrimary.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    else -> {
                        Text(
                            text = p?.nextInstruction ?: "Mengarahkan ke tujuan",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val d = p?.nextDistanceM
                        Text(
                            text = when {
                                d == null -> nav.destination.name
                                d < 12.0 -> "Sekarang · ${nav.destination.name}"
                                else -> "dalam ${formatDistance(d)} · ${nav.destination.name}"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onPrimary.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (nav.rerouteError != null && !nav.rerouting) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = nav.rerouteError,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onPrimary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRetryReroute) {
                    Text("Coba lagi", style = MaterialTheme.typography.labelMedium, color = colors.onPrimary)
                }
            }
        }
    }
}

@Composable
private fun NavBottomBar(
    nav: NavigationUiState,
    now: Long,
    onFinish: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    val shape = RoundedCornerShape(26.dp)
    val p = nav.progress
    val arrived = p?.arrived == true
    val remainingM = p?.remainingM ?: nav.route.distanceM
    val remainingS = p?.remainingS ?: nav.route.durationS
    val etaMs = now + (remainingS * 1000.0).toLong()
    PaperCard(
        modifier = Modifier.shadow(18.dp, shape, clip = false),
        contentPadding = 16.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (arrived) "Sudah sampai" else formatDuration((remainingS * 1000.0).toLong()),
                    style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Lora),
                    color = colors.primary,
                    maxLines = 1,
                )
                Text(
                    text = if (arrived) {
                        "Perjalanan tetap tercatat otomatis"
                    } else {
                        "${formatDistance(remainingM)} · tiba ${formatTime(etaMs)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Auto-track · ${formatSpeed(nav.speedKmh)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = extras.coral,
                    maxLines = 1,
                )
                val toll = nav.tollRoute
                if (toll.usesToll) {
                    val traveled = p?.traveledM ?: 0.0
                    val remainingToll = toll.remainingSegments(traveled, nav.paidTollKeys)
                    Text(
                        text = if (remainingToll.isEmpty()) {
                            "Tol ${formatRp(toll.totalRp)} · sudah dipotong dari Flazz"
                        } else {
                            "Tol tersisa ${formatRp(remainingToll.sumOf { it.rateRp })} · ${remainingToll.size} gerbang"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val lastToll = nav.lastTollEvent
                if (lastToll != null) {
                    Text(
                        text = "Tap Flazz otomatis · ${lastToll.roadName} −${formatRp(lastToll.amountRp)} · ${lastToll.cardText}",
                        style = MaterialTheme.typography.labelSmall,
                        color = extras.teal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            JejakButton(
                text = if (arrived) "Selesai" else "Stop",
                onClick = onFinish,
                icon = Icons.Rounded.Stop,
                variant = JejakButtonVariant.Danger,
            )
        }
    }
}

// ------------------------------------------------------------------ Google Maps overlays

private data class MapPaint(
    val user: Int,
    val route: Int,
    val dest: Int,
    val start: Int,
    val track: Int,
    val casing: Int,
    val accuracyFill: Int,
    val accuracyStroke: Int,
    val traveled: Int,
    val alt: Int,
    val trafficSlow: Int,
    val trafficJam: Int,
    val tollBg: Int,
    val tollFg: Int,
)

private class GoogleMapOverlays(
    private val map: GoogleMap,
    private val context: Context,
    private val paint: MapPaint,
) {
    private val density = context.resources.displayMetrics.density
    private val userIcon = vectorMarkerDescriptor(context, R.drawable.ic_map_user, 34f)
    private val carIcon = vectorMarkerDescriptor(context, R.drawable.ic_map_car, 46f)
    private val destIcon = vectorMarkerDescriptor(context, R.drawable.ic_map_dest, 40f)
    private val startIcon = vectorMarkerDescriptor(context, R.drawable.ic_map_start, 34f)

    private var userMarker: Marker? = null
    private var carMarker: Marker? = null
    private var destMarker: Marker? = null
    private var startMarker: Marker? = null
    private var accuracy: Circle? = null
    private var routeCasing: Polyline? = null
    private val trafficLines = mutableListOf<Polyline>()
    private var traveledLine: Polyline? = null
    private var trackLine: Polyline? = null
    private val alternativeLines = mutableListOf<Polyline>()
    private val tollMarkers = mutableListOf<Marker>()
    private val tollIcons = mutableMapOf<String, BitmapDescriptor>()

    private fun toLatLngs(points: List<LatLon>): List<LatLng> = points.map { LatLng(it.lat, it.lon) }

    private fun placeMarker(
        existing: Marker?,
        position: LatLng,
        icon: BitmapDescriptor?,
        anchorX: Float,
        anchorY: Float,
        visible: Boolean,
        z: Float,
    ): Marker? {
        if (!visible) {
            existing?.isVisible = false
            return existing
        }
        if (existing != null) {
            existing.position = position
            existing.isVisible = true
            return existing
        }
        if (icon == null) return existing
        return runCatching {
            map.addMarker(MarkerOptions().position(position).icon(icon).anchor(anchorX, anchorY).zIndex(z))
        }.getOrNull()
    }

    private fun line(existing: Polyline?, pts: List<LatLng>, color: Int, width: Float, z: Float): Polyline? {
        if (pts.size < 2) {
            existing?.isVisible = false
            return existing
        }
        if (existing != null) {
            existing.points = pts
            existing.color = color
            existing.width = width
            existing.isVisible = true
            return existing
        }
        return runCatching {
            map.addPolyline(
                PolylineOptions().addAll(pts).color(color).width(width).zIndex(z)
            )
        }.getOrNull()
    }

    /**
     * Draws only real data: device fixes, recorded track points, Google Routes
     * geometry, and the chosen destination.
     */
    fun render(
        fix: LocationFix?,
        destination: PlaceResult?,
        route: RouteInfo?,
        routeFrom: LatLon?,
        track: List<TrackPoint>,
        navigation: Boolean = false,
        traveledM: Double? = null,
        snapped: LatLon? = null,
        snapCar: Boolean = false,
        bearingDeg: Float? = null,
        alternatives: List<RouteInfo> = emptyList(),
        tollSegments: List<TollSegment> = emptyList(),
    ) {
        updateAlternatives(alternatives)
        updateTollMarkers(tollSegments)
        if (fix != null) {
            val pos = LatLng(fix.lat, fix.lon)
            userMarker = placeMarker(userMarker, pos, userIcon, 0.5f, 0.5f, true, 3f)
            val radius = max(8f, fix.accuracyM).toDouble()
            val circle = accuracy
            if (circle == null) {
                accuracy = runCatching {
                    map.addCircle(
                        CircleOptions().center(pos).radius(radius)
                            .fillColor(paint.accuracyFill).strokeColor(paint.accuracyStroke).strokeWidth(2f).zIndex(0f)
                    )
                }.getOrNull()
            } else {
                circle.center = pos
                circle.radius = radius
                circle.isVisible = true
            }
        } else {
            userMarker?.isVisible = false
            accuracy?.isVisible = false
        }

        // While navigating, the plain location dot becomes a moving car icon
        // that points along the current road bearing.
        val carPos: LatLng? = when {
            snapCar && snapped != null -> LatLng(snapped.lat, snapped.lon)
            fix != null -> LatLng(fix.lat, fix.lon)
            snapped != null -> LatLng(snapped.lat, snapped.lon)
            else -> null
        }
        if (navigation && carPos != null && carIcon != null) {
            val marker = placeMarker(carMarker, carPos, carIcon, 0.5f, 0.5f, true, 4f)
            if (marker != null) {
                carMarker = marker
                marker.isFlat = true
                marker.rotation = bearingDeg ?: 0f
                userMarker?.isVisible = false
                // The car sits on the road; a GPS circle beside it would only look like an error.
                if (snapCar) accuracy?.isVisible = false
            }
        } else {
            carMarker?.isVisible = false
            if (navigation && fix != null) userMarker?.isVisible = true
        }

        if (destination != null) {
            destMarker = placeMarker(
                destMarker, LatLng(destination.lat, destination.lon), destIcon, 0.5f, 1.0f, true, 2f,
            )
        } else {
            destMarker?.isVisible = false
        }

        val routePoints = route?.points.orEmpty()
        if (route != null && routePoints.size >= 2) {
            val remainingPts: List<LatLon>
            val traveledPts: List<LatLon>
            if (navigation && traveledM != null) {
                remainingPts = NavigationEngine.remainingPoints(routePoints, traveledM, snapped)
                traveledPts = NavigationEngine.traveledPoints(routePoints, traveledM, snapped)
            } else {
                remainingPts = routePoints
                traveledPts = emptyList()
            }
            val remaining = toLatLngs(remainingPts)
            val traveled = toLatLngs(traveledPts)
            traveledLine = line(traveledLine, traveled, paint.traveled, 7f, 1f)
            if (remaining.size >= 2) {
                routeCasing = line(routeCasing, remaining, paint.casing, 16f, 2f)
                val colored: List<TrafficSegment> = if (route.traffic.isNotEmpty()) {
                    Traffic.segments(
                        points = routePoints,
                        intervals = route.traffic,
                        traveledM = if (navigation) traveledM else null,
                        snapped = if (navigation) snapped else null,
                    )
                } else {
                    listOf(TrafficSegment(remainingPts, Traffic.NORMAL))
                }
                updateTrafficLines(colored)
            } else {
                routeCasing?.isVisible = false
                updateTrafficLines(emptyList())
            }
        } else {
            routeCasing?.isVisible = false
            updateTrafficLines(emptyList())
            traveledLine?.isVisible = false
        }

        if (routeFrom != null) {
            startMarker = placeMarker(
                startMarker, LatLng(routeFrom.lat, routeFrom.lon), startIcon, 0.5f, 0.5f, true, 1f,
            )
        } else {
            startMarker?.isVisible = false
        }

        val trackPts = track.map { LatLng(it.lat, it.lon) }
        trackLine = line(trackLine, trackPts, paint.track, 8f, 2f)
    }

    fun fitRoute(points: List<LatLon>) {
        if (points.size < 2) return
        val builder = LatLngBounds.Builder()
        points.forEach { builder.include(LatLng(it.lat, it.lon)) }
        val bounds = builder.build()
        // Leave room for the top search field and the compact bottom route sheet so the
        // selected route and alternatives stay visible on the map.
        runCatching {
            map.setPadding(
                0,
                (118 * density).toInt().coerceAtLeast(100),
                0,
                (430 * density).toInt().coerceAtLeast(360),
            )
        }
        val padding = (36 * density).toInt().coerceAtLeast(48)
        runCatching { map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, padding)) }
            .onFailure {
                val center = bounds.center
                runCatching { map.moveCamera(CameraUpdateFactory.newLatLngZoom(center, 14f)) }
            }
    }

    fun resetPadding() {
        runCatching { map.setPadding(0, 0, 0, 0) }
    }

    /** Immediate (non-animated) camera lock onto the car at a fixed zoom. */
    fun jumpTo(lat: Double, lon: Double, zoom: Double, bearingDeg: Float = 0f, tilt: Float = 0f) {
        val pos = CameraPosition.Builder()
            .target(LatLng(lat, lon))
            .zoom(zoom.toFloat())
            .bearing(bearingDeg)
            .tilt(tilt)
            .build()
        runCatching { map.moveCamera(CameraUpdateFactory.newCameraPosition(pos)) }
    }

    fun centerOn(lat: Double, lon: Double, zoom: Double, bearingDeg: Float = 0f, tilt: Float = 0f) {
        val pos = CameraPosition.Builder()
            .target(LatLng(lat, lon))
            .zoom(zoom.toFloat())
            .bearing(bearingDeg)
            .tilt(tilt)
            .build()
        runCatching { map.animateCamera(CameraUpdateFactory.newCameraPosition(pos)) }
    }

    fun follow(lat: Double, lon: Double, bearingDeg: Float = 0f, tilt: Float = 0f) {
        // Keep the user's current zoom level; recenter and orient according to compass mode.
        val pos = CameraPosition.Builder()
            .target(LatLng(lat, lon))
            .zoom(map.cameraPosition.zoom)
            .bearing(bearingDeg)
            .tilt(tilt)
            .build()
        runCatching { map.moveCamera(CameraUpdateFactory.newCameraPosition(pos)) }
    }

    fun setOrientation(bearingDeg: Float, tilt: Float) {
        val pos = CameraPosition.Builder(map.cameraPosition)
            .bearing(bearingDeg)
            .tilt(tilt)
            .build()
        runCatching { map.animateCamera(CameraUpdateFactory.newCameraPosition(pos)) }
    }

    private fun updateTrafficLines(segments: List<TrafficSegment>) {
        segments.forEachIndexed { index, seg ->
            val pts = toLatLngs(seg.points)
            val color = when (seg.speed) {
                Traffic.SLOW -> paint.trafficSlow
                Traffic.JAM -> paint.trafficJam
                else -> paint.route
            }
            val existing = trafficLines.getOrNull(index)
            if (pts.size >= 2) {
                if (existing != null) {
                    existing.points = pts
                    existing.color = color
                    existing.isVisible = true
                } else {
                    runCatching {
                        map.addPolyline(PolylineOptions().addAll(pts).color(color).width(9.5f).zIndex(3f))
                    }.getOrNull()?.let { trafficLines.add(it) }
                }
            } else {
                existing?.isVisible = false
            }
        }
        for (i in segments.size until trafficLines.size) trafficLines[i].isVisible = false
    }

    private fun updateTollMarkers(segments: List<TollSegment>) {
        segments.forEachIndexed { index, segment ->
            val icon = tollIcons[segment.shortLabel]
                ?: tollPillDescriptor(context, segment.shortLabel, paint.tollBg, paint.tollFg)
                    ?.also { tollIcons[segment.shortLabel] = it }
                ?: return@forEachIndexed
            val pos = LatLng(segment.midPoint.lat, segment.midPoint.lon)
            val existing = tollMarkers.getOrNull(index)
            if (existing != null) {
                existing.position = pos
                existing.setIcon(icon)
                existing.isVisible = true
            } else {
                runCatching {
                    map.addMarker(
                        MarkerOptions()
                            .position(pos)
                            .icon(icon)
                            .anchor(0.5f, 0.5f)
                            .zIndex(3.5f),
                    )
                }.getOrNull()?.let { tollMarkers.add(it) }
            }
        }
        for (i in segments.size until tollMarkers.size) tollMarkers[i].isVisible = false
    }

    private fun updateAlternatives(routes: List<RouteInfo>) {
        routes.forEachIndexed { index, route ->
            val pts = toLatLngs(route.points)
            if (pts.size >= 2) {
                val existing = alternativeLines.getOrNull(index)
                if (existing != null) {
                    existing.points = pts
                    existing.isVisible = true
                } else {
                    runCatching {
                        map.addPolyline(
                            PolylineOptions().addAll(pts).color(paint.alt).width(8.5f).zIndex(1.5f)
                        )
                    }.getOrNull()?.let { alternativeLines.add(it) }
                }
            } else {
                alternativeLines.getOrNull(index)?.isVisible = false
            }
        }
        for (i in routes.size until alternativeLines.size) alternativeLines[i].isVisible = false
    }
}

@Composable
private fun DepartureReminderDialog(
    dest: PlaceResult,
    routeInfo: RouteInfo,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    val defaultTime = remember {
        val zdt = java.time.Instant.ofEpochMilli(System.currentTimeMillis()).atZone(java.time.ZoneId.of("Asia/Jakarta"))
        String.format(java.util.Locale.US, "%02d:00", (zdt.hour + 1) % 24)
    }
    var timeText by rememberSaveable { mutableStateOf(defaultTime) }
    var buffer by rememberSaveable { mutableStateOf(5) }
    val parts = Regex("^(\\d{1,2})[:.](\\d{2})$").find(timeText.trim())
    val hour = parts?.groupValues?.get(1)?.toIntOrNull()
    val minute = parts?.groupValues?.get(2)?.toIntOrNull()
    val now = System.currentTimeMillis()
    val plan = if (hour != null && minute != null) {
        DeparturePlanner.plan(now, hour, minute, routeInfo.durationS, buffer)
    } else null
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("Pengingat berangkat", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Tujuan: ${dest.name}", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                Spacer(Modifier.height(4.dp))
                Text("Perjalanan Google Routes ± ${formatDuration((routeInfo.durationS * 1000).toLong())}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                JejakTextField(
                    value = timeText,
                    onValueChange = { input ->
                        timeText = input.filter { it.isDigit() || it == ':' || it == '.' }.take(5)
                    },
                    placeholder = "07:30",
                    label = "Target jam tiba (WIB, HH:mm)",
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Text("Buffer tambahan", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 5, 10, 15).forEach { b ->
                        FilterChip(
                            selected = buffer == b,
                            onClick = { buffer = b },
                            label = { Text("$b mnt", style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (plan != null) {
                    Text(
                        text = "Berangkat ± ${formatTime(plan.departAtMs)}${if (plan.nextDay) " (besok)" else ""} → tiba ${formatTime(plan.arriveAtMs)}",
                        style = MaterialTheme.typography.titleSmall,
                        color = extras.teal,
                    )
                    Text(
                        "Notifikasi berbunyi saat waktunya berangkat. Alarm bisa bergeser beberapa menit bila HP sedang Doze.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = if (parts == null) "Format jam: HH:mm, contoh 07:30." else "Waktu berangkat sudah lewat/terlalu mepet — pilih jam tiba yang lebih malam.",
                        style = MaterialTheme.typography.bodySmall,
                        color = extras.coral,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = plan != null,
                onClick = {
                    val p = plan ?: return@TextButton
                    DepartureStore.add(
                        context,
                        DepartureReminder(
                            id = UUID.randomUUID().toString(),
                            destName = dest.name,
                            destDetail = dest.detail,
                            lat = dest.lat,
                            lon = dest.lon,
                            departAtMs = p.departAtMs,
                            arriveAtMs = p.arriveAtMs,
                            travelDurationS = routeInfo.durationS,
                            bufferMin = buffer,
                            createdAt = now,
                        ),
                    )
                    runCatching {
                        Toast.makeText(context, "Pengingat berangkat ${formatTime(p.departAtMs)} disetel", Toast.LENGTH_SHORT).show()
                    }
                    onSaved()
                },
            ) {
                Text("Setel pengingat", style = MaterialTheme.typography.labelLarge, color = if (plan != null) colors.primary else colors.onSurfaceVariant)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
        },
    )
}

private fun Context.openUrl(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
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

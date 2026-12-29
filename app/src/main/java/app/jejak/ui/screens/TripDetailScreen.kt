package app.jejak.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.ElectricCar
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.PolylineOptions
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import app.jejak.data.TRIP_TAGS
import app.jejak.R
import app.jejak.data.Trip
import app.jejak.data.owns
import app.jejak.data.formatDateTime
import app.jejak.data.formatDistance
import app.jejak.data.formatDuration
import app.jejak.data.formatRp
import app.jejak.data.formatSpeed
import app.jejak.data.formatTime
import app.jejak.ui.components.EmptyState
import app.jejak.ui.components.JejakButton
import app.jejak.ui.components.JejakButtonVariant
import app.jejak.ui.components.JejakDivider
import app.jejak.ui.components.JejakTextField
import app.jejak.ui.components.Kicker
import app.jejak.ui.components.LineSparkline
import app.jejak.ui.components.PaperCard
import app.jejak.ui.components.RoundIconButton
import app.jejak.ui.components.StatBlock
import app.jejak.ui.components.categoryIcon
import app.jejak.ui.components.shortPlace
import app.jejak.ui.components.tripRouteTitle
import app.jejak.ui.theme.LocalJejakColors
import app.jejak.ui.theme.Lora
import app.jejak.viewmodel.JejakViewModel
import kotlin.math.roundToInt

@Composable
fun TripDetailScreen(vm: JejakViewModel, tripId: String, onBack: () -> Unit) {
    val trips by vm.trips.collectAsStateWithLifecycle()
    val expenses by vm.expenses.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val activeProfile by vm.profile.collectAsStateWithLifecycle()
    val trip = trips.firstOrNull { it.id == tripId }
    // The car this trip was driven in; legacy trips ("") belong to the default car.
    val tripVehicle = trip?.let { t -> profiles.firstOrNull { it.owns(t.vehicleId) } } ?: activeProfile
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current

    var confirmDelete by remember { mutableStateOf(false) }
    var showAddExpense by remember { mutableStateOf(false) }
    var receiptVersion by remember { mutableStateOf(0) }
    val pickReceipt = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            if (bytes != null && bytes.isNotEmpty() && bytes.size <= 8 * 1024 * 1024) {
                vm.saveTripReceipt(tripId, bytes)
                receiptVersion++
            }
        }
    }

    if (trip == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(20.dp),
        ) {
            RoundIconButton(
                icon = Icons.Rounded.ArrowBack,
                contentDescription = "Kembali",
                onClick = onBack,
            )
            Spacer(Modifier.height(24.dp))
            EmptyState(
                icon = Icons.Rounded.Flag,
                title = "Perjalanan tidak ditemukan",
                message = "Catatan ini mungkin sudah dihapus.",
                actionText = "Kembali",
                onAction = onBack,
            )
        }
        return
    }

    val tripExpenses = expenses.filter { it.tripId == trip.id }
    val tripCost = tripExpenses.sumOf { it.amountRp }
    val speeds = remember(trip.id) {
        trip.points.map { it.speedKmh.toFloat() }
    }
    val avgAccuracy = remember(trip.id) {
        if (trip.points.isEmpty()) 0 else trip.points.map { it.accuracyM }.average().roundToInt()
    }
    var note by rememberSaveable(trip.id) { mutableStateOf(trip.note) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 12.dp,
            bottom = 36.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "detail-top") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(
                    icon = Icons.Rounded.ArrowBack,
                    contentDescription = "Kembali",
                    onClick = onBack,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Kicker("Detail perjalanan")
                    Text(
                        text = formatDateTime(trip.startedAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                RoundIconButton(
                    icon = Icons.Rounded.Delete,
                    contentDescription = "Hapus perjalanan",
                    onClick = { confirmDelete = true },
                    containerColor = extras.coralSoft,
                    tint = extras.coral,
                    borderColor = extras.coral.copy(alpha = 0.3f),
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = tripRouteTitle(trip),
                style = MaterialTheme.typography.headlineLarge.copy(fontFamily = Lora, fontWeight = FontWeight.Bold),
                color = colors.onBackground,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${formatTime(trip.startedAt)} – ${formatTime(trip.endedAt)} · ${trip.points.size} titik GPS",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }

        item(key = "detail-map") {
            TripMapPreview(
                trip = trip,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .border(1.dp, colors.outlineVariant, RoundedCornerShape(26.dp)),
            )
        }

        item(key = "detail-stats") {
            PaperCard(contentPadding = 18.dp) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatBlock(
                        value = formatDistance(trip.distanceM),
                        label = "Jarak",
                        icon = Icons.Rounded.Straighten,
                        valueColor = colors.primary,
                        modifier = Modifier.weight(1f),
                    )
                    StatBlock(
                        value = formatDuration(trip.durationMs),
                        label = "Durasi",
                        icon = Icons.Rounded.Timer,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatBlock(
                        value = formatSpeed(trip.maxSpeedKmh),
                        label = "Kecepatan maks",
                        icon = Icons.Rounded.Speed,
                        modifier = Modifier.weight(1f),
                    )
                    StatBlock(
                        value = formatSpeed(trip.avgSpeedKmh),
                        label = "Rata-rata",
                        icon = Icons.Rounded.Speed,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(14.dp))
                JejakDivider()
                Spacer(Modifier.height(12.dp))
                PlaceRow(
                    icon = Icons.Rounded.Place,
                    label = "Titik awal",
                    value = trip.startName ?: "Tidak terdeteksi nama tempat",
                )
                Spacer(Modifier.height(8.dp))
                PlaceRow(
                    icon = Icons.Rounded.Flag,
                    label = "Titik akhir",
                    value = trip.endName ?: "Tidak terdeteksi nama tempat",
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Akurasi rata-rata GPS ± $avgAccuracy m. Jarak dihitung dari titik asli perangkat.",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }

        item(key = "detail-speed") {
            PaperCard(contentPadding = 18.dp) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Kicker("Profil kecepatan")
                        Text("Dari GPS ke GPS", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                    }
                    Text(
                        text = "maks ${formatSpeed(trip.maxSpeedKmh)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(14.dp))
                if (speeds.size >= 2) {
                    LineSparkline(
                        values = speeds,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp),
                        color = colors.primary,
                    )
                } else {
                    Text(
                        text = "Butuh minimal 2 titik GPS untuk menggambar grafik kecepatan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "detail-expenses") {
            PaperCard(contentPadding = 18.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Kicker("Biaya perjalanan")
                        Text(
                            text = formatRp(tripCost),
                            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Lora),
                            color = colors.onSurface,
                        )
                    }
                    Text(
                        text = "${tripExpenses.size} catatan",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                if (tripExpenses.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    tripExpenses.forEach { expense ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = categoryIcon(expense.category),
                                contentDescription = null,
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (expense.note.isBlank()) expense.category else expense.note,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = formatRp(expense.amountRp),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                JejakButton(
                    text = if (tripVehicle.isElectric) "Catat isi daya" else "Catat bensin",
                    onClick = { showAddExpense = true },
                    icon = Icons.Rounded.Add,
                    variant = JejakButtonVariant.Tonal,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (profiles.size > 1) {
            item(key = "detail-vehicle") {
                PaperCard(contentPadding = 18.dp) {
                    Kicker("Kendaraan")
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        profiles.forEach { car ->
                            FilterChip(
                                selected = car.id == tripVehicle.id,
                                onClick = { vm.setTripVehicle(trip.id, car.id) },
                                label = { Text(car.label, style = MaterialTheme.typography.labelMedium) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (car.isElectric) Icons.Rounded.ElectricCar else Icons.Rounded.DirectionsCar,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Jarak perjalanan ini dihitung ke analisa konsumsi ${tripVehicle.label}. Salah mobil? Pilih yang benar.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "detail-tag-receipt") {
            val receiptBmp = remember(trip.receiptFile, receiptVersion) {
                vm.tripReceiptFile(trip)?.let { BitmapFactory.decodeFile(it.absolutePath) }
            }
            PaperCard(contentPadding = 18.dp) {
                Kicker("Tag perjalanan")
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TRIP_TAGS.forEach { tag ->
                        val selected = trip.tag.equals(tag, ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = { vm.setTripTag(trip.id, if (selected) "" else tag) },
                            label = { Text(tag, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (trip.tag.isBlank()) "Tanpa tag — pilih Kerja/Pribadi/Komuter untuk filter laporan & rekap reimburse." else "Masuk rekap tag ${trip.tag} (laporan & reimburse).",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                JejakDivider()
                Spacer(Modifier.height(12.dp))
                Kicker("Foto struk")
                Spacer(Modifier.height(6.dp))
                if (receiptBmp != null) {
                    Image(
                        bitmap = receiptBmp.asImageBitmap(),
                        contentDescription = "Foto struk perjalanan",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .clip(RoundedCornerShape(14.dp)),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        JejakButton(
                            text = "Ganti foto",
                            onClick = { pickReceipt.launch("image/*") },
                            variant = JejakButtonVariant.Tonal,
                            modifier = Modifier.weight(1f),
                        )
                        JejakButton(
                            text = "Hapus foto",
                            onClick = {
                                vm.clearTripReceipt(trip.id)
                                receiptVersion++
                            },
                            variant = JejakButtonVariant.Outline,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Text(
                        text = "Belum ada foto struk. Lampirkan struk bensin/tol/parkir untuk rekap reimburse.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    JejakButton(
                        text = "Pilih foto struk",
                        onClick = { pickReceipt.launch("image/*") },
                        variant = JejakButtonVariant.Tonal,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        item(key = "detail-note") {
            PaperCard(contentPadding = 18.dp) {
                Kicker("Catatan perjalanan")
                Spacer(Modifier.height(8.dp))
                JejakTextField(
                    value = note,
                    onValueChange = { note = it.take(240) },
                    placeholder = "Contoh: lewat tol, mampir makan siang…",
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                JejakButton(
                    text = "Simpan catatan",
                    onClick = { vm.setTripNote(trip.id, note) },
                    enabled = note != trip.note,
                    variant = JejakButtonVariant.Tonal,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item(key = "detail-footer") {
            Text(
                text = "Peta, rute & tempat: Google Maps. Kecepatan & jarak: sensor GPS perangkat.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }

    if (showAddExpense) {
        AddExpenseDialog(
            trips = listOf(trip),
            title = if (tripVehicle.isElectric) "Catat isi daya" else "Catat bensin",
            initialTripId = trip.id,
            electric = tripVehicle.isElectric,
            onDismiss = { showAddExpense = false },
            onSave = { e ->
                vm.addExpense(
                    e.amountRp, e.category, e.note, e.tripId, e.liters, e.odometerKm,
                    kwh = e.kwh, batteryStartPct = e.batteryStartPct, batteryEndPct = e.batteryEndPct,
                    vehicleId = tripVehicle.id,
                )
                showAddExpense = false
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = colors.surface,
            title = { Text("Hapus perjalanan?", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    "Rekaman rute, jarak, dan kecepatan perjalanan ini akan dihapus permanen. Catatan pengeluaran tetap ada, hanya tidak lagi terhubung ke perjalanan.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.deleteTrip(trip.id)
                    onBack()
                }) { Text("Hapus", color = extras.coral) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun PlaceRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TripMapPreview(trip: Trip, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    val density = context.resources.displayMetrics.density
    var map by remember { mutableStateOf<GoogleMap?>(null) }
    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            getMapAsync { g ->
                g.uiSettings.isCompassEnabled = false
                g.uiSettings.isMyLocationButtonEnabled = false
                g.uiSettings.isZoomControlsEnabled = false
                g.uiSettings.isMapToolbarEnabled = false
                g.uiSettings.setAllGesturesEnabled(false)
                map = g
            }
        }
    }
    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDestroy()
        }
    }
    AndroidView(factory = { mapView }, modifier = modifier)

    LaunchedEffect(map, trip.id) {
        val g = map ?: return@LaunchedEffect
        if (trip.points.size < 2) return@LaunchedEffect
        g.clear()
        val pts = trip.points.map { LatLng(it.lat, it.lon) }
        g.addPolyline(
            PolylineOptions().addAll(pts).color(colors.surface.toArgb()).width(12f).zIndex(1f)
        )
        g.addPolyline(
            PolylineOptions().addAll(pts).color(extras.mapRoute.toArgb()).width(7f).zIndex(2f)
        )
        runCatching {
            vectorMarkerDescriptor(context, R.drawable.ic_map_start, 34f)?.let { icon ->
                g.addMarker(MarkerOptions().position(pts.first()).icon(icon).anchor(0.5f, 0.5f))
            }
            vectorMarkerDescriptor(context, R.drawable.ic_map_dest, 40f)?.let { icon ->
                g.addMarker(MarkerOptions().position(pts.last()).icon(icon).anchor(0.5f, 1f))
            }
        }
        val bounds = LatLngBounds.Builder().apply { pts.forEach { include(it) } }.build()
        val pad = (48 * density).toInt().coerceAtLeast(60)
        runCatching { g.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad)) }
            .onFailure { g.moveCamera(CameraUpdateFactory.newLatLngZoom(bounds.center, 14f)) }
    }
}

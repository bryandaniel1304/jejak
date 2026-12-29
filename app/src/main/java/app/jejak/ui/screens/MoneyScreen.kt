package app.jejak.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.nfc.NfcAdapter
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jejak.data.CHARGE_TYPES
import app.jejak.data.CarProfile
import app.jejak.data.FUEL_TYPES
import app.jejak.data.FuelAnalysis
import app.jejak.data.FuelAnalyzer
import app.jejak.data.FlazzCard
import app.jejak.data.FlazzCards
import app.jejak.data.FlazzCheck
import app.jejak.data.TollCharge
import app.jejak.data.owns
import app.jejak.data.Parking
import app.jejak.data.ParkingPlace
import app.jejak.data.ParkingStay
import app.jejak.data.Trip
import app.jejak.data.Expense
import app.jejak.data.FLAZZ_SPEND_CATEGORIES
import app.jejak.data.FlazzTx
import app.jejak.data.KIND_SPEND
import app.jejak.data.KIND_TOPUP
import app.jejak.data.flazzBalance
import app.jejak.data.fuelByCategory
import app.jejak.data.fuelTotal
import app.jejak.data.flazzSpentTotal
import app.jejak.data.flazzTopUpTotal
import app.jejak.data.formatDayLabel
import app.jejak.data.formatDistance
import app.jejak.data.formatDuration
import app.jejak.data.formatKmPerLiter
import app.jejak.data.formatKwh
import app.jejak.data.owns
import app.jejak.data.formatLiters
import app.jejak.data.formatRp
import app.jejak.data.formatTime
import app.jejak.data.startOfMonthMs
import app.jejak.data.startOfTodayMs
import app.jejak.ui.components.EmptyState
import app.jejak.ui.components.JejakButton
import app.jejak.ui.components.JejakButtonVariant
import app.jejak.ui.components.JejakDivider
import app.jejak.ui.components.JejakTextField
import app.jejak.ui.components.Kicker
import app.jejak.ui.components.PaperCard
import app.jejak.ui.components.PillTag
import app.jejak.ui.components.RoundIconButton
import app.jejak.ui.components.SectionTitle
import app.jejak.ui.components.categoryIcon
import app.jejak.ui.components.shortPlace
import app.jejak.ui.theme.LocalJejakColors
import app.jejak.ui.theme.Lora
import app.jejak.viewmodel.JejakViewModel
import kotlin.math.abs

@Composable
fun MoneyScreen(vm: JejakViewModel, bottomInset: Dp, onOpenProfile: () -> Unit = {}) {
    val allExpenses by vm.expenses.collectAsStateWithLifecycle()
    val allFlazz by vm.flazz.collectAsStateWithLifecycle()
    val allTrips by vm.trips.collectAsStateWithLifecycle()
    val activeProfile by vm.profile.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    // Money is kept per car; this only picks which car's books are shown, not the car being driven.
    var shownCarId by rememberSaveable { mutableStateOf<String?>(null) }
    val profile = profiles.firstOrNull { it.id == shownCarId } ?: activeProfile
    val carId = FlazzCards.carId(profile.id)
    val expenses = remember(allExpenses, profile.id) { allExpenses.filter { profile.owns(it.vehicleId) } }
    val trips = remember(allTrips, profile.id) { allTrips.filter { profile.owns(it.vehicleId) } }
    val flazz = remember(allFlazz, allTrips, profiles, carId) {
        FlazzCards.ledgers(allFlazz, allTrips, profiles)[carId].orEmpty()
    }
    val card = remember(allFlazz, allTrips, profiles, carId) {
        FlazzCards.all(allFlazz, allTrips, profiles).firstOrNull { it.carId == carId }
            ?: FlazzCard(carId, profile.label, flazzBalance(flazz), flazz.any { it.isTopUp }, named = false)
    }
    val scans by vm.flazzScans.collectAsStateWithLifecycle()
    val parkingPlaces by vm.parkingPlaces.collectAsStateWithLifecycle()
    val activeTrip by vm.active.collectAsStateWithLifecycle()
    val activeId = activeTrip?.id
    val activeHasPoints = activeTrip?.points?.isNotEmpty() == true
    val activeStartName = activeTrip?.startName
    val parkingStays = remember(allTrips, activeId, activeHasPoints, activeStartName, carId, parkingPlaces) {
        Parking.stays(allTrips, activeTrip, limit = 40, places = parkingPlaces).filter { it.vehicleId == carId }.take(8)
    }
    var checkingBalance by remember { mutableStateOf(false) }
    var parkingToEdit by remember { mutableStateOf<ParkingStay?>(null) }
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current

    var tab by rememberSaveable { mutableStateOf(0) }
    var showAddExpense by remember { mutableStateOf(false) }
    var flazzKind by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var pendingScanTime by remember { mutableStateOf<Long?>(null) }
    var scannedUid by remember { mutableStateOf<String?>(null) }
    var nfcMessage by remember { mutableStateOf<String?>(null) }
    val nfcAdapter = remember { NfcAdapter.getDefaultAdapter(context) }

    // Real NFC reader: when scanning, listen for any contactless card; a tap records the
    // exact date/time + card UID and opens the Flazz tap form (nominal stays manual because
    // the Flazz balance is stored in encrypted sectors the phone cannot read).
    DisposableEffect(scanning, card) {
        val activity = context.findActivity()
        val adapter = nfcAdapter
        if (scanning && adapter != null && activity != null) {
            val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or
                NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
            val callback = NfcAdapter.ReaderCallback { tag ->
                val uid = tag.id?.joinToString("") { b -> "%02X".format(b) }.orEmpty()
                val suffix = uid.takeLast(4).ifBlank { "????" }
                val scanTime = System.currentTimeMillis()
                activity.runOnUiThread {
                    vm.recordFlazzScan(suffix, scanTime)
                    scanning = false
                    // The balance itself is encrypted: a scan opens the form to type it in.
                    if (card.hasBalance) checkingBalance = true else flazzKind = KIND_TOPUP
                    nfcMessage = "Kartu •$suffix terdeteksi · scan tercatat ${formatDayLabel(scanTime)} ${formatTime(scanTime)}. Isi saldo kartunya."
                }
            }
            runCatching { adapter.enableReaderMode(activity, callback, flags, null) }
            onDispose { runCatching { adapter.disableReaderMode(activity) } }
        } else {
            onDispose { }
        }
    }
    var expenseToDelete by remember { mutableStateOf<Expense?>(null) }
    var flazzToDelete by remember { mutableStateOf<FlazzTx?>(null) }

    val now = System.currentTimeMillis()
    val todayStart = startOfTodayMs(now)
    val monthStart = startOfMonthMs(now)
    val fuelExpenses = expenses.filter { !it.fromFlazz }
    val monthFuel = fuelTotal(expenses, monthStart, now + 1_000L)
    val todayFuel = fuelTotal(expenses, todayStart, now + 1_000L)
    val balance = card.balanceRp
    val monthTopUp = flazzTopUpTotal(flazz, monthStart, now + 1_000L)
    val monthTap = flazzSpentTotal(flazz, monthStart, now + 1_000L)
    val categories = fuelByCategory(expenses, monthStart, now + 1_000L)
    val categoryMax = categories.maxOfOrNull { it.second } ?: 0L
    val groupedExpenses = fuelExpenses.groupBy { formatDayLabel(it.timeMs) }
    val fuelAnalysis = remember(profile, expenses, trips) { FuelAnalyzer.analyze(profile, expenses, trips) }
    val hasElectric = profiles.any { it.isElectric }
    val energyWord = if (profile.isElectric) "Listrik" else "Bensin"
    val addLabel = if (profile.isElectric) "Catat isi daya" else "Catat bensin"
    val addIcon = if (profile.isElectric) Icons.Rounded.EvStation else Icons.Rounded.LocalGasStation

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
        item(key = "money-header") {
            Column(Modifier.padding(top = 6.dp)) {
                Kicker("$energyWord & Flazz")
                Text(
                    text = "Uang",
                    style = MaterialTheme.typography.displayMedium.copy(fontFamily = Lora, fontWeight = FontWeight.Bold),
                    color = colors.onBackground,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (hasElectric) {
                        "Catat isi bensin, isi daya mobil listrik, dan kartu Flazz-mu — semua angka dari catatan aslimu."
                    } else {
                        "Catat pengisian bensin dan kartu Flazz-mu — semua angka dari catatan aslimu."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }

        if (profiles.size > 1) {
            item(key = "car-picker") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    profiles.forEach { car ->
                        FilterChip(
                            selected = car.id == profile.id,
                            onClick = { shownCarId = car.id },
                            label = { Text(car.label, style = MaterialTheme.typography.labelLarge) },
                            leadingIcon = {
                                Icon(
                                    if (car.isElectric) Icons.Rounded.EvStation else Icons.Rounded.LocalGasStation,
                                    contentDescription = if (car.isElectric) "Mobil listrik" else "Mobil bensin",
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                        )
                    }
                }
            }
        }

        item(key = "flazz-hero") {
            FlazzHeroCard(
                card = card,
                monthTopUpRp = monthTopUp,
                monthTapRp = monthTap,
                onTopUp = { flazzKind = KIND_TOPUP },
                onTap = { flazzKind = KIND_SPEND },
                onCheck = { checkingBalance = true },
            )
        }

        item(key = "tabs") {
            SegmentedTabs(
                selected = tab,
                labels = listOf(energyWord, "Flazz"),
                onSelect = { tab = it },
            )
        }

        if (tab == 0) {
            item(key = "expense-summary") {
                PaperCard(contentPadding = 18.dp) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f)) {
                            Kicker("$energyWord bulan ini")
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = formatRp(monthFuel),
                                style = MaterialTheme.typography.headlineLarge.copy(fontFamily = Lora),
                                color = colors.onSurface,
                            )
                            Text(
                                text = "Hari ini ${formatRp(todayFuel)} · ${fuelExpenses.size} catatan ${energyWord.lowercase()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        PillTag(
                            text = "Rupiah",
                            containerColor = colors.surfaceContainerHigh,
                            contentColor = colors.onSurfaceVariant,
                        )
                    }
                    if (categories.isNotEmpty()) {
                        Spacer(Modifier.height(16.dp))
                        categories.take(4).forEach { (cat, amount) ->
                            CategoryBar(
                                category = cat,
                                amountRp = amount,
                                fraction = if (categoryMax > 0L) amount.toFloat() / categoryMax else 0f,
                            )
                            Spacer(Modifier.height(9.dp))
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    JejakButton(
                        text = addLabel,
                        onClick = { showAddExpense = true },
                        icon = addIcon,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item(key = "fuel-analysis") {
                FuelAnalysisCard(
                    analysis = fuelAnalysis,
                    profile = profile,
                    onOpenProfile = onOpenProfile,
                )
            }

            if (fuelExpenses.isEmpty()) {
                item(key = "expense-empty") {
                    EmptyState(
                        icon = addIcon,
                        title = if (profile.isElectric) "Belum ada catatan isi daya" else "Belum ada catatan bensin",
                        message = if (profile.isElectric) {
                            "Catat setiap charging (rumah, SPKLU, …) dengan nominal dan kWh atau % baterai. Total harian dan bulanan dihitung otomatis."
                        } else {
                            "Catat setiap pengisian bensin (Pertalite, Pertamax, Solar, …). Total harian dan bulanan bensin dihitung otomatis."
                        },
                        actionText = addLabel,
                        onAction = { showAddExpense = true },
                    )
                }
            } else {
                groupedExpenses.forEach { (day, items) ->
                    item(key = "day-$day") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = day,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = formatRp(items.sumOf { it.amountRp }),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    items(items.size, key = { i -> "exp-${items[i].id}" }) { i ->
                        val expense = items[i]
                        MoneyRow(
                            icon = categoryIcon(expense.category),
                            title = if (expense.note.isBlank()) expense.category else expense.note,
                            subtitle = buildString {
                                append(expense.category)
                                if (expense.liters > 0.0) {
                                    append(" · ")
                                    append(formatLiters(expense.liters))
                                }
                                if (expense.kwh > 0.0) {
                                    append(" · ")
                                    append(formatKwh(expense.kwh))
                                }
                                if (expense.batteryStartPct >= 0 && expense.batteryEndPct >= 0) {
                                    append(" · ${expense.batteryStartPct}→${expense.batteryEndPct}%")
                                }
                                if (profiles.size > 1) {
                                    profiles.firstOrNull { it.owns(expense.vehicleId) }?.let { append(" · ${it.label}") }
                                }
                                append(" · ")
                                append(formatTime(expense.timeMs))
                                if (expense.fromFlazz) append(" · Flazz")
                                val trip = trips.firstOrNull { it.id == expense.tripId }
                                val tripName = shortPlace(trip?.destinationName ?: trip?.endName)
                                if (tripName != null) append(" · $tripName")
                            },
                            amountText = formatRp(expense.amountRp),
                            amountColor = extras.coral,
                            onClick = { expenseToDelete = expense },
                        )
                    }
                }
            }
        } else {
            item(key = "flazz-scan") {
                PaperCard(contentPadding = 14.dp) {
                    if (scanning) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp, color = colors.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Tempelkan kartu Flazz ke belakang HP…", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                                Text("NFC aktif · waktu scan & ID kartu dicatat otomatis", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        JejakButton(
                            text = "Batal scan",
                            onClick = { scanning = false },
                            variant = JejakButtonVariant.Outline,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else if (nfcAdapter == null) {
                        Text(
                            text = "HP ini tidak punya pembaca NFC, jadi kartu Flazz belum bisa di-scan langsung.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    } else {
                        JejakButton(
                            text = "Scan kartu Flazz (NFC)",
                            onClick = {
                                if (!nfcAdapter.isEnabled) {
                                    nfcMessage = "NFC masih mati. Aktifkan NFC dulu, lalu scan lagi."
                                    runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                                } else {
                                    nfcMessage = null
                                    pendingScanTime = null
                                    scannedUid = null
                                    scanning = true
                                }
                            },
                            icon = Icons.Rounded.Nfc,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Scan mencatat tanggal, jam, dan ID kartu otomatis. Saldo Flazz terenkripsi, jadi angkanya diisi sendiri lewat Cek saldo. Saat navigasi melewati gerbang tol, tarif tol otomatis dicatat sebagai tap Flazz kategori Tol.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    if (nfcMessage != null && !scanning) {
                        Spacer(Modifier.height(6.dp))
                        Text(nfcMessage!!, style = MaterialTheme.typography.bodySmall, color = extras.teal)
                    }
                }
            }
            item(key = "flazz-actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    JejakButton(
                        text = "Top up",
                        onClick = {
                            pendingScanTime = null
                            scannedUid = null
                            flazzKind = KIND_TOPUP
                        },
                        icon = Icons.Rounded.Add,
                        modifier = Modifier.weight(1f),
                    )
                    JejakButton(
                        text = "Catat tap",
                        onClick = {
                            pendingScanTime = null
                            scannedUid = null
                            flazzKind = KIND_SPEND
                        },
                        icon = Icons.Rounded.CreditCard,
                        variant = JejakButtonVariant.Tonal,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (parkingStays.isNotEmpty()) {
                item(key = "flazz-parking") {
                    PaperCard(contentPadding = 14.dp) {
                        Kicker("Parkir")
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Lokasi dan lama parkir dibaca dari perjalananmu. Tarif boleh diatur supaya otomatis terpotong. Yang tidak diatur masuk lewat Cek saldo mingguan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        parkingStays.forEach { stay ->
                            val place = Parking.placeAt(parkingPlaces, stay.lat, stay.lon)
                            val paid = flazz.firstOrNull { it.id == stay.id }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { parkingToEdit = stay }
                                    .padding(vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = place?.name ?: stay.placeName ?: "Lokasi parkir",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${formatDayLabel(stay.fromMs)} ${formatTime(stay.fromMs)} · ${stay.lengthText}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = when {
                                        paid != null -> "− ${formatRp(paid.amountRp)}"
                                        place == null -> "Atur tarif"
                                        place.free -> "Gratis"
                                        !stay.exitKnown && !place.isFlat -> "Isi lama parkir"
                                        else -> "Tidak dipotong"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = when {
                                        paid != null -> extras.coral
                                        place == null || (!stay.exitKnown && place.isPaid && !place.isFlat) -> colors.primary
                                        else -> colors.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }
            }
            if (scans.isNotEmpty()) {
                item(key = "flazz-scans") {
                    PaperCard(contentPadding = 14.dp) {
                        Kicker("Scan kartu NFC terakhir")
                        Spacer(Modifier.height(6.dp))
                        scans.take(3).forEach { scan ->
                            Row(
                                modifier = Modifier.padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Nfc, contentDescription = null, tint = extras.teal, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Kartu •${scan.uid}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${formatDayLabel(scan.timeMs)} · ${formatTime(scan.timeMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            if (flazz.isEmpty()) {
                item(key = "flazz-empty") {
                    EmptyState(
                        icon = Icons.Rounded.CreditCard,
                        title = "Ledger Flazz masih kosong",
                        message = "Flazz tidak punya API publik. Catat top-up dan tap (parkir, transit, dll.) — saat navigasi lewat gerbang tol, tarif tol otomatis mengurangi saldo Flazz di sini.",
                        actionText = "Catat saldo awal",
                        onAction = { flazzKind = KIND_TOPUP },
                    )
                }
            } else {
                item(key = "flazz-title") {
                    SectionTitle(kicker = "Ledger", title = "Riwayat Flazz")
                }
                items(flazz.size, key = { i -> "flazz-${flazz[i].id}" }) { i ->
                    val tx = flazz[i]
                    MoneyRow(
                        icon = categoryIcon(tx.category.ifBlank { "Flazz" }),
                        title = tx.note.ifBlank { if (tx.isTopUp) "Top up Flazz" else (tx.category.ifBlank { "Tap Flazz" }) },
                        subtitle = buildString {
                            append(if (tx.isTopUp) "Top up" else tx.category.ifBlank { "Tap" })
                            append(" · ")
                            append(formatDayLabel(tx.timeMs))
                            append(" ")
                            append(formatTime(tx.timeMs))
                        },
                        amountText = (if (tx.isTopUp) "+ " else "− ") + formatRp(tx.amountRp),
                        amountColor = if (tx.isTopUp) extras.success else extras.coral,
                        onClick = { flazzToDelete = tx },
                    )
                }
            }
        }

        item(key = "money-footer") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Ketuk catatan untuk melihat & menghapus. Semua data tersimpan di HP ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }

    if (showAddExpense) {
        AddExpenseDialog(
            trips = trips,
            title = if (profile.isElectric) "Catat isi daya" else "Catat bensin",
            electric = profile.isElectric,
            onDismiss = { showAddExpense = false },
            onSave = { e ->
                vm.addExpense(
                    e.amountRp, e.category, e.note, e.tripId, e.liters, e.odometerKm,
                    kwh = e.kwh, batteryStartPct = e.batteryStartPct, batteryEndPct = e.batteryEndPct,
                    vehicleId = profile.id,
                )
                showAddExpense = false
            },
        )
    }

    val kind = flazzKind
    if (kind != null) {
        val scanTime = if (kind == KIND_SPEND) pendingScanTime else null
        val scanCard = if (kind == KIND_SPEND) scannedUid else null
        FlazzEntryDialog(
            kind = kind,
            card = card,
            trips = trips,
            initialNote = if (scanCard != null) "Scan kartu •$scanCard" else "",
            scanTimeMs = scanTime,
            onDismiss = {
                flazzKind = null
                pendingScanTime = null
                scannedUid = null
            },
            onSave = { amount, category, note, tripId ->
                if (kind == KIND_TOPUP) {
                    if (card.hasBalance) vm.addFlazzTopUp(amount, note, carId)
                    else vm.addFlazzTopUp(FlazzCards.openingTopUp(card, amount), note.ifBlank { "Saldo awal" }, carId)
                } else vm.addFlazzSpend(amount, category, note, tripId, carId, timeMs = scanTime ?: System.currentTimeMillis())
                flazzKind = null
                pendingScanTime = null
                scannedUid = null
            },
        )
    }

    if (checkingBalance) {
        FlazzCheckDialog(
            card = card,
            loadMissed = { vm.missedTolls(carId) },
            onDismiss = { checkingBalance = false },
            onSave = { actual, topUp, missed ->
                vm.closeFlazzCheck(carId, actual, topUp, missed)
                checkingBalance = false
            },
        )
    }

    parkingToEdit?.let { stay ->
        ParkingTariffDialog(
            stay = stay,
            existing = Parking.placeAt(parkingPlaces, stay.lat, stay.lon),
            alreadyPaid = flazz.any { it.id == stay.id },
            onDismiss = { parkingToEdit = null },
            onSave = { place, charged ->
                vm.saveParkingPlace(place, charged)
                parkingToEdit = null
            },
        )
    }

    val delExpense = expenseToDelete
    if (delExpense != null) {
        ConfirmDeleteDialog(
            title = "Hapus catatan bensin?",
            message = "${delExpense.category} ${formatRp(delExpense.amountRp)} akan dihapus dari catatan bensin.",
            onConfirm = {
                vm.deleteExpense(delExpense.id)
                expenseToDelete = null
            },
            onDismiss = { expenseToDelete = null },
        )
    }

    val delFlazz = flazzToDelete
    if (delFlazz != null) {
        ConfirmDeleteDialog(
            title = "Hapus transaksi Flazz?",
            message = "${if (delFlazz.isTopUp) "Top up" else "Tap"} ${formatRp(delFlazz.amountRp)} akan dihapus dari ledger Flazz.",
            onConfirm = {
                vm.deleteFlazz(delFlazz.id)
                flazzToDelete = null
            },
            onDismiss = { flazzToDelete = null },
        )
    }
}

@Composable
private fun FlazzHeroCard(
    card: FlazzCard,
    monthTopUpRp: Long,
    monthTapRp: Long,
    onTopUp: () -> Unit,
    onTap: () -> Unit,
    onCheck: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(colors.secondary, colors.primary)))
            .padding(22.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (card.named) "SALDO FLAZZ · ${card.label.uppercase()}" else "SALDO FLAZZ",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSecondary.copy(alpha = 0.75f),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (card.hasBalance) formatRp(card.balanceRp) else "—",
                    style = MaterialTheme.typography.displaySmall.copy(fontFamily = Lora, fontWeight = FontWeight.Bold),
                    color = colors.onSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.onSecondary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CreditCard,
                    contentDescription = null,
                    tint = extras.gold,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Column {
                Text(
                    text = "Top up bulan ini",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSecondary.copy(alpha = 0.7f),
                )
                Text(
                    text = formatRp(monthTopUpRp),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSecondary,
                )
            }
            Column {
                Text(
                    text = "Tap bulan ini",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSecondary.copy(alpha = 0.7f),
                )
                Text(
                    text = formatRp(monthTapRp),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSecondary,
                )
            }
        }
        if (!card.hasBalance) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Isi saldo kartu ini sekarang. Setelah itu tol dan parkir otomatis menguranginya.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSecondary.copy(alpha = 0.8f),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            JejakButton(
                text = if (card.hasBalance) "Top up" else "Isi saldo",
                onClick = onTopUp,
                icon = Icons.Rounded.Add,
                containerColor = colors.onSecondary,
                contentColor = colors.secondary,
                modifier = Modifier.weight(1f),
            )
            JejakButton(
                text = "Catat tap",
                onClick = onTap,
                icon = Icons.Rounded.CreditCard,
                variant = JejakButtonVariant.Outline,
                containerColor = Color.Transparent,
                contentColor = colors.onSecondary,
                modifier = Modifier.weight(1f),
            )
        }
        if (card.hasBalance) {
            Spacer(Modifier.height(10.dp))
            JejakButton(
                text = "Cek saldo mingguan",
                onClick = onCheck,
                variant = JejakButtonVariant.Outline,
                containerColor = Color.Transparent,
                contentColor = colors.onSecondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SegmentedTabs(selected: Int, labels: List<String>, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .padding(4.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val isSelected = selected == index
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (isSelected) colors.surface else Color.Transparent)
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) colors.onSurface else colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CategoryBar(category: String, amountRp: Long, fraction: Float) {
    val colors = MaterialTheme.colorScheme
    val animated by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 220f),
        label = "catBar",
    )
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = categoryIcon(category),
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = category,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = formatRp(amountRp),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(CircleShape)
                .background(colors.surfaceContainerHigh),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animated)
                    .height(7.dp)
                    .clip(CircleShape)
                    .background(colors.primary),
            )
        }
    }
}

@Composable
private fun MoneyRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    amountText: String,
    amountColor: Color,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    PaperCard(onClick = onClick, contentPadding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = amountText,
                style = MaterialTheme.typography.titleSmall,
                color = amountColor,
                maxLines = 1,
            )
        }
    }
}

// ------------------------------------------------------------------ dialogs

@Composable
private fun FuelAnalysisCard(
    analysis: FuelAnalysis,
    profile: CarProfile,
    onOpenProfile: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    PaperCard(contentPadding = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Kicker(if (analysis.electric) "Analisa konsumsi listrik" else "Analisa konsumsi bensin")
            Spacer(Modifier.weight(1f))
            if (profile.isComplete) {
                PillTag(
                    text = "Akurasi ± ${analysis.confidencePercent}%",
                    containerColor = extras.tealSoft,
                    contentColor = extras.teal,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (!profile.isComplete) {
            Text(
                text = "Profil mobil belum diisi",
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (analysis.electric) {
                    "Isi tipe mobil dan konsumsi acuan (km/kWh) di Profil. Setelah itu tiap isi daya (kWh atau % baterai + odometer/jarak) dipakai untuk menghitung konsumsi yang makin akurat."
                } else {
                    "Isi tipe mobil, bahan bakar, dan konsumsi acuan di Profil. Setelah itu tiap pengisian bensin (liter asli + odometer/jarak) dipakai untuk menghitung konsumsi yang makin akurat."
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            JejakButton(
                text = "Isi profil mobil",
                onClick = onOpenProfile,
                icon = Icons.Rounded.DirectionsCar,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = FuelAnalyzer.formatRate(analysis, analysis.estimatedKmPerLiter),
                        style = MaterialTheme.typography.headlineLarge.copy(fontFamily = Lora, fontWeight = FontWeight.SemiBold),
                        color = colors.primary,
                    )
                    Text(
                        text = "Perkiraan konsumsi · acuan awal ${FuelAnalyzer.formatRate(analysis, analysis.baselineKmPerLiter)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                RoundIconButton(
                    icon = Icons.Rounded.Edit,
                    contentDescription = "Ubah profil mobil",
                    onClick = onOpenProfile,
                )
            }
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceContainerHigh),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((analysis.confidencePercent / 100f).coerceIn(0.04f, 1f))
                        .height(7.dp)
                        .clip(CircleShape)
                        .background(colors.primary),
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (analysis.electric) {
                    "${analysis.samples.size} sampel nyata dari ${analysis.fillCount} kali isi daya · makin sering dicatat, makin akurat"
                } else {
                    "${analysis.samples.size} sampel nyata dari ${analysis.fillCount} pengisian · makin sering catat isi bensin, makin akurat"
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            if (analysis.note != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = analysis.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = extras.coral,
                )
            }
            val last = analysis.lastSample
            if (last != null) {
                Spacer(Modifier.height(12.dp))
                JejakDivider()
                Spacer(Modifier.height(10.dp))
                Kicker(if (analysis.electric) "Analisa isi daya terakhir" else "Analisa pengisian terakhir")
                Spacer(Modifier.height(4.dp))
                val amount = { v: Double -> FuelAnalyzer.formatAmount(analysis, v) }
                val rate = { v: Double -> FuelAnalyzer.formatRate(analysis, v) }
                Text(
                    text = "${if (analysis.electric) "Terpakai" else "Terisi"} ${amount(last.liters)} untuk ${formatDistance(last.distanceKm * 1000)} → ${rate(last.kmPerLiter)}" +
                        " (jarak dari ${if (last.source == "odometer") "odometer" else "perjalanan tercatat"}).",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurface,
                )
                val deltaText = String.format(
                    java.util.Locale("id", "ID"),
                    if (analysis.electric) "%+.1f kWh" else "%+.1f L",
                    analysis.lastLitersDelta,
                )
                Text(
                    text = "Perkiraan sebelumnya ${amount(last.predictedLiters)} · selisih $deltaText → estimasi diperbarui ke ${rate(last.estimateAfter)}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniStat(
                    value = if (analysis.avgPricePerLiterRp > 0) formatRp(analysis.avgPricePerLiterRp) else "—",
                    label = if (analysis.electric) "Harga rata-rata/kWh" else "Harga rata-rata/L",
                    modifier = Modifier.weight(1f),
                )
                MiniStat(
                    value = if (analysis.costPerKmRp > 0) "${formatRp(analysis.costPerKmRp)}/km" else "—",
                    label = if (analysis.electric) "Biaya listrik" else "Biaya bensin",
                    modifier = Modifier.weight(1f),
                )
                MiniStat(
                    value = if (analysis.estimatedRangeKm > 0) formatDistance(analysis.estimatedRangeKm * 1000) else "—",
                    label = if (analysis.electric) "Est. baterai penuh" else "Est. tangki penuh",
                    modifier = Modifier.weight(1f),
                )
            }
            if (analysis.totalLiters > 0.0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Total ${FuelAnalyzer.formatAmount(analysis, analysis.totalLiters)} · ${formatRp(analysis.totalFuelCostRp)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MiniStat(value: String, label: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = modifier) {
        Text(text = value, style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** What the fuel / charging form returns. kWh and battery levels are only set for an electric car. */
data class EnergyEntry(
    val amountRp: Long,
    val category: String,
    val note: String,
    val tripId: String?,
    val liters: Double = 0.0,
    val odometerKm: Double = 0.0,
    val kwh: Double = 0.0,
    val batteryStartPct: Int = -1,
    val batteryEndPct: Int = -1,
)

private fun decimalText(input: String): String {
    var clean = input.filter { it.isDigit() || it == ',' || it == '.' }.take(6)
    val firstSep = clean.indexOfFirst { it == ',' || it == '.' }
    if (firstSep >= 0) {
        clean = clean.substring(0, firstSep + 1) + clean.substring(firstSep + 1).filter { it.isDigit() }
    }
    return clean
}

/** Fuel fill form, or for an [electric] car the charging form (kWh and/or battery %). */
@Composable
fun AddExpenseDialog(
    trips: List<Trip>,
    title: String,
    onDismiss: () -> Unit,
    onSave: (EnergyEntry) -> Unit,
    initialTripId: String? = null,
    electric: Boolean = false,
    initialCategory: String = if (electric) CHARGE_TYPES.first() else FUEL_TYPES.first(),
) {
    val colors = MaterialTheme.colorScheme
    var amountText by rememberSaveable { mutableStateOf("") }
    var litersText by rememberSaveable { mutableStateOf("") }
    var kwhText by rememberSaveable { mutableStateOf("") }
    var startPctText by rememberSaveable { mutableStateOf("") }
    var endPctText by rememberSaveable { mutableStateOf("") }
    var odoText by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(initialCategory) }
    var note by rememberSaveable { mutableStateOf("") }
    var tripId by rememberSaveable { mutableStateOf(initialTripId) }
    val amount = amountText.toLongOrNull() ?: 0L
    val liters = litersText.replace(',', '.').toDoubleOrNull() ?: 0.0
    val kwh = kwhText.replace(',', '.').toDoubleOrNull() ?: 0.0
    val startPct = startPctText.toIntOrNull()?.takeIf { it in 0..100 } ?: -1
    val endPct = endPctText.toIntOrNull()?.takeIf { it in 0..100 } ?: -1
    val odometer = odoText.toDoubleOrNull() ?: 0.0
    val batteryValid = startPct >= 0 && endPct > startPct
    val canSave = amount > 0L && if (electric) (kwh > 0.0 || batteryValid) else liters > 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                JejakTextField(
                    value = amountText,
                    onValueChange = { input -> amountText = input.filter { it.isDigit() }.take(9) },
                    placeholder = "0",
                    label = "Nominal (Rp)",
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (amount > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = formatRp(amount),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.primary,
                    )
                }
                Spacer(Modifier.height(10.dp))
                if (electric) {
                    JejakTextField(
                        value = kwhText,
                        onValueChange = { kwhText = decimalText(it) },
                        placeholder = "Contoh: 24,6",
                        label = "Energi terisi (kWh)",
                        keyboardType = KeyboardType.Decimal,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = when {
                            kwh > 0.0 && amount > 0L -> "± ${formatRp((amount / kwh).toLong())}/kWh · ${formatKwh(kwh)} · dipakai untuk analisa konsumsi"
                            else -> "Lihat di aplikasi SPKLU atau charger. Boleh kosong bila % baterai diisi."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        JejakTextField(
                            value = startPctText,
                            onValueChange = { startPctText = it.filter { ch -> ch.isDigit() }.take(3) },
                            placeholder = "20",
                            label = "Baterai awal (%)",
                            keyboardType = KeyboardType.Number,
                            modifier = Modifier.weight(1f),
                        )
                        JejakTextField(
                            value = endPctText,
                            onValueChange = { endPctText = it.filter { ch -> ch.isDigit() }.take(3) },
                            placeholder = "80",
                            label = "Baterai akhir (%)",
                            keyboardType = KeyboardType.Number,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (startPctText.isNotEmpty() && endPctText.isNotEmpty() && !batteryValid) {
                            "Baterai akhir harus lebih tinggi dari baterai awal (0–100%)."
                        } else {
                            "Opsional, tapi paling akurat: % baterai dari layar mobil sebelum & sesudah charging."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (startPctText.isNotEmpty() && endPctText.isNotEmpty() && !batteryValid) {
                            LocalJejakColors.current.coral
                        } else {
                            colors.onSurfaceVariant
                        },
                    )
                } else {
                    JejakTextField(
                        value = litersText,
                        onValueChange = { litersText = decimalText(it) },
                        placeholder = "Contoh: 32,5",
                        label = "Isi bensin sebenarnya (liter)",
                        keyboardType = KeyboardType.Decimal,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = when {
                            liters > 0.0 && amount > 0L && liters >= 1.0 -> "± ${formatRp((amount / liters).toLong())}/L · ${formatLiters(liters)} · dipakai untuk analisa konsumsi"
                            liters > 0.0 -> "Dipakai untuk analisa konsumsi"
                            else -> "Wajib diisi agar konsumsi bensin bisa dianalisa otomatis."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(10.dp))
                JejakTextField(
                    value = odoText,
                    onValueChange = { input -> odoText = input.filter { it.isDigit() }.take(7) },
                    placeholder = "Contoh: 45230",
                    label = "Odometer km (opsional, bantu akurasi)",
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    if (electric) "Tempat isi daya" else "Jenis bensin",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (if (electric) CHARGE_TYPES else FUEL_TYPES).forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                JejakTextField(
                    value = note,
                    onValueChange = { note = it.take(80) },
                    placeholder = if (electric) "Contoh: SPKLU PLN, fast charging…" else "Contoh: isi full di SPBU Pertamina…",
                    label = "Catatan (opsional)",
                    modifier = Modifier.fillMaxWidth(),
                )
                if (trips.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("Kaitkan ke perjalanan", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    TripChips(trips = trips, selectedId = tripId, onSelect = { tripId = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    onSave(
                        EnergyEntry(
                            amountRp = amount,
                            category = category,
                            note = note,
                            tripId = tripId,
                            liters = if (electric) 0.0 else liters,
                            odometerKm = odometer,
                            kwh = if (electric) kwh else 0.0,
                            batteryStartPct = if (electric && batteryValid) startPct else -1,
                            batteryEndPct = if (electric && batteryValid) endPct else -1,
                        )
                    )
                },
            ) {
                Text("Simpan", style = MaterialTheme.typography.labelLarge, color = if (canSave) colors.primary else colors.onSurfaceVariant)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
        },
    )
}

/** Regular balance check: missed tolls are booked first, the rest of the difference becomes parking. */
@Composable
private fun FlazzCheckDialog(
    card: FlazzCard,
    loadMissed: suspend () -> List<TollCharge>,
    onDismiss: () -> Unit,
    onSave: (Long, Long, List<TollCharge>) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var actualText by rememberSaveable { mutableStateOf("") }
    var topUpText by rememberSaveable { mutableStateOf("") }
    val missed by produceState<List<TollCharge>?>(null) { value = loadMissed() }
    val found = missed
    val actual = actualText.toLongOrNull()
    val topUp = topUpText.toLongOrNull() ?: 0L
    val canSave = found != null && actual != null
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                "Cek saldo Flazz" + if (card.named) " · ${card.label}" else "",
                style = MaterialTheme.typography.headlineSmall,
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                JejakTextField(
                    value = actualText,
                    onValueChange = { input -> actualText = input.filter { it.isDigit() }.take(9) },
                    placeholder = "0",
                    label = "Saldo asli di kartu (Rp)",
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.fillMaxWidth(),
                )
                JejakTextField(
                    value = topUpText,
                    onValueChange = { input -> topUpText = input.filter { it.isDigit() }.take(9) },
                    placeholder = "Kosongkan kalau tidak ada",
                    label = "Top up yang belum dicatat (Rp)",
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Saldo di Jejak ${formatRp(card.balanceRp)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface,
                )
                Text(
                    text = when {
                        found == null -> "Mengecek tol dari semua perjalanan…"
                        found.isEmpty() -> "Semua tol dari perjalanan terekam sudah tercatat."
                        else -> "Tol terlewat, ikut dicatat:\n" + found.joinToString("\n") {
                            "${formatDayLabel(it.timeMs)} · ${it.plaza.label} · ${formatRp(it.amountRp)}"
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface,
                )
                if (found != null && actual != null) {
                    val gap = FlazzCheck.gap(card.balanceRp, found.sumOf { it.amountRp }, topUp, actual)
                    Text(
                        text = when {
                            gap > 0L -> "Selisih ${formatRp(gap)} masuk kategori Parkir."
                            gap < 0L -> "Saldo asli lebih ${formatRp(-gap)}. Dicatat sebagai top up yang belum tercatat."
                            else -> "Saldo cocok."
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = canSave, onClick = { if (found != null && actual != null) onSave(actual, topUp, found) }) {
                Text("Simpan", style = MaterialTheme.typography.labelLarge, color = if (canSave) colors.primary else colors.onSurfaceVariant)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
        },
    )
}

/** Parking tariff of one place; the first save can also charge the stay it was opened from. */
@Composable
private fun ParkingTariffDialog(
    stay: ParkingStay,
    existing: ParkingPlace?,
    alreadyPaid: Boolean,
    onDismiss: () -> Unit,
    onSave: (ParkingPlace, ParkingStay?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    fun initial(v: Long?) = v?.takeIf { it > 0L }?.toString().orEmpty()
    var name by rememberSaveable(stay.id) { mutableStateOf(existing?.name ?: stay.placeName.orEmpty()) }
    var free by rememberSaveable(stay.id) { mutableStateOf(existing?.free ?: false) }
    var first by rememberSaveable(stay.id) { mutableStateOf(initial(existing?.firstHourRp)) }
    var next by rememberSaveable(stay.id) { mutableStateOf(initial(existing?.nextHourRp)) }
    var max by rememberSaveable(stay.id) { mutableStateOf(initial(existing?.maxPerDayRp)) }
    var freeMin by rememberSaveable(stay.id) { mutableStateOf(initial(existing?.freeMinutes?.toLong())) }
    var chargeThis by rememberSaveable(stay.id) { mutableStateOf(true) }
    val place = ParkingPlace(
        id = existing?.id ?: "place-${stay.id}",
        name = name.trim().ifBlank { "Lokasi parkir" },
        lat = existing?.lat ?: stay.lat,
        lon = existing?.lon ?: stay.lon,
        firstHourRp = first.toLongOrNull() ?: 0L,
        nextHourRp = next.toLongOrNull() ?: 0L,
        maxPerDayRp = max.toLongOrNull() ?: 0L,
        freeMinutes = freeMin.toIntOrNull() ?: 0,
        free = free,
    )
    var hours by rememberSaveable(stay.id) { mutableStateOf("") }
    val askHours = !stay.exitKnown && !alreadyPaid && place.isPaid && !place.isFlat
    val billed = if (askHours) hours.toIntOrNull()?.takeIf { it > 0 }?.let(stay::lasting) else stay
    val fee = billed?.let { Parking.fee(place, it) } ?: 0L
    val canSave = free || place.firstHourRp > 0L
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("Tarif parkir", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                JejakTextField(
                    value = name,
                    onValueChange = { name = it.take(60) },
                    placeholder = "Contoh: nama ruko atau mall",
                    label = "Nama tempat",
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !free, onClick = { free = false }, label = { Text("Berbayar") })
                    FilterChip(selected = free, onClick = { free = true }, label = { Text("Gratis") })
                }
                if (!free) {
                    @Composable
                    fun number(value: String, label: String, hint: String, onChange: (String) -> Unit) = JejakTextField(
                        value = value,
                        onValueChange = { onChange(it.filter { ch -> ch.isDigit() }.take(7)) },
                        placeholder = hint,
                        label = label,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    number(first, "Jam pertama (Rp)", "Lihat di struk parkir") { first = it }
                    number(next, "Tiap jam berikutnya (Rp)", "0 = tarif sekali masuk") { next = it }
                    number(max, "Maksimal per hari (Rp, opsional)", "Kosong = tanpa batas") { max = it }
                    number(freeMin, "Gratis menit pertama (opsional)", "Contoh: 10") { freeMin = it }
                    if (askHours) {
                        number(hours, "Lama parkir ini (jam)", "Jam keluar tidak terekam") { hours = it.take(3) }
                    }
                    if (canSave && billed != null) {
                        Text(
                            text = "Parkir ini (${billed.lengthText}) = ${formatRp(fee)}",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.primary,
                        )
                    }
                    if (alreadyPaid) {
                        Text(
                            text = "Parkir ini sudah tercatat. Perubahan tarif berlaku mulai parkir berikutnya.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    } else {
                        FilterChip(
                            selected = chargeThis,
                            onClick = { chargeThis = !chargeThis },
                            label = { Text(if (chargeThis) "✓ Potong saldo untuk parkir ini" else "Jangan potong untuk parkir ini") },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = canSave, onClick = { onSave(place, billed.takeIf { !free && chargeThis && !alreadyPaid }) }) {
                Text("Simpan", style = MaterialTheme.typography.labelLarge, color = if (canSave) colors.primary else colors.onSurfaceVariant)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
        },
    )
}

@Composable
private fun FlazzEntryDialog(
    kind: String,
    card: FlazzCard,
    trips: List<Trip>,
    initialNote: String = "",
    scanTimeMs: Long? = null,
    onDismiss: () -> Unit,
    onSave: (Long, String, String, String?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    val isTopUp = kind == KIND_TOPUP
    val opening = isTopUp && !card.hasBalance
    var amountText by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(FLAZZ_SPEND_CATEGORIES.first()) }
    var note by rememberSaveable(initialNote) { mutableStateOf(initialNote) }
    var tripId by rememberSaveable { mutableStateOf<String?>(null) }
    val amount = amountText.toLongOrNull() ?: 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = when {
                    opening -> "Saldo awal Flazz"
                    isTopUp -> "Top up Flazz"
                    else -> "Catat tap Flazz"
                } + if (card.named) " · ${card.label}" else "",
                style = MaterialTheme.typography.headlineSmall,
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (scanTimeMs != null && !isTopUp) {
                    Text(
                        text = "Hasil scan NFC · ${formatDayLabel(scanTimeMs)} ${formatTime(scanTimeMs)} (waktu tercatat otomatis)",
                        style = MaterialTheme.typography.labelMedium,
                        color = extras.teal,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                if (!isTopUp && card.hasBalance) {
                    Text(
                        text = "Saldo saat ini ${formatRp(card.balanceRp)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                JejakTextField(
                    value = amountText,
                    onValueChange = { input -> amountText = input.filter { it.isDigit() }.take(9) },
                    placeholder = "0",
                    label = if (opening) "Saldo kartu sekarang (Rp)" else if (isTopUp) "Nominal top up (Rp)" else "Nominal tap (Rp)",
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (amount > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = formatRp(amount),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.primary,
                    )
                }
                if (!isTopUp && card.hasBalance && amount > card.balanceRp && card.balanceRp >= 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Nominal melebihi saldo tercatat. Pastikan top-up sudah dicatat.",
                        style = MaterialTheme.typography.bodySmall,
                        color = extras.coral,
                    )
                }
                if (!isTopUp) {
                    Spacer(Modifier.height(12.dp))
                    Text("Jenis tap", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FLAZZ_SPEND_CATEGORIES.forEach { cat ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { category = cat },
                                label = { Text(cat, style = MaterialTheme.typography.labelMedium) },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                JejakTextField(
                    value = note,
                    onValueChange = { note = it.take(80) },
                    placeholder = if (isTopUp) "Contoh: top up di Indomaret" else "Contoh: tol JORR, parkir mall…",
                    label = "Catatan (opsional)",
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!isTopUp && trips.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("Kaitkan ke perjalanan", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    TripChips(trips = trips, selectedId = tripId, onSelect = { tripId = it })
                }
                if (isTopUp) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (opening) {
                            "Cek saldo di mesin top up atau aplikasi bank, lalu isi angkanya. Tap yang sudah tercatat tidak dikurangi dua kali."
                        } else {
                            "Top up juga menambah saldo. Tap otomatis dicatat sebagai pengeluaran kategori Flazz."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = amount > 0,
                onClick = { onSave(amount, category, note, tripId) },
            ) {
                Text("Simpan", style = MaterialTheme.typography.labelLarge, color = if (amount > 0) colors.primary else colors.onSurfaceVariant)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
        },
    )
}

@Composable
private fun TripChips(trips: List<Trip>, selectedId: String?, onSelect: (String?) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterChip(
            selected = selectedId == null,
            onClick = { onSelect(null) },
            label = { Text("Tanpa perjalanan", style = MaterialTheme.typography.labelMedium) },
        )
        trips.take(4).forEach { trip ->
            val label = shortPlace(trip.destinationName ?: trip.endName)
                ?: shortPlace(trip.startName)
                ?: "Perjalanan ${formatTime(trip.startedAt)}"
            FilterChip(
                selected = selectedId == trip.id,
                onClick = { onSelect(trip.id) },
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun ConfirmDeleteDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Icon(Icons.Rounded.Delete, contentDescription = null, tint = extras.coral, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Hapus", color = extras.coral, style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

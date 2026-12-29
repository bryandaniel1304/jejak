package app.jejak.ui.screens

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.ElectricCar
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material3.FilterChip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jejak.data.CarProfile
import app.jejak.data.FUEL_TYPES
import app.jejak.data.POWERTRAIN_ELECTRIC
import app.jejak.data.POWERTRAIN_FUEL
import app.jejak.data.formatKwh
import app.jejak.data.TRANSMISSIONS
import app.jejak.ui.components.JejakButton
import app.jejak.ui.components.JejakTextField
import app.jejak.ui.components.Kicker
import app.jejak.ui.components.PaperCard
import app.jejak.ui.components.RoundIconButton
import app.jejak.ui.theme.LocalJejakColors
import app.jejak.ui.theme.Lora
import app.jejak.viewmodel.JejakViewModel
import app.jejak.service.CarBluetooth

/**
 * Car profile: the starting reference for the adaptive fuel-consumption
 * analysis. The manufacturer km/L is only the first guess; real fill-ups
 * recorded in Uang → Bensin refine it over time.
 */
@Composable
fun ProfileScreen(vm: JejakViewModel, onBack: () -> Unit) {
    val saved by vm.profile.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    var creatingNew by rememberSaveable { mutableStateOf(false) }
    val formKey = listOf(saved.id, saved.updatedAt.toString(), creatingNew.toString())

    var name by rememberSaveable(formKey) { mutableStateOf(if (creatingNew) "" else saved.name) }
    var carType by rememberSaveable(formKey) { mutableStateOf(if (creatingNew) "" else saved.carType) }
    var yearText by rememberSaveable(formKey) { mutableStateOf(if (!creatingNew && saved.year > 0) saved.year.toString() else "") }
    var fuelType by rememberSaveable(formKey) { mutableStateOf(if (creatingNew) "Pertalite" else saved.fuelType) }
    var transmission by rememberSaveable(formKey) { mutableStateOf(if (creatingNew) "Otomatis" else saved.transmission) }
    var ccText by rememberSaveable(formKey) { mutableStateOf(if (!creatingNew && saved.engineCc > 0) saved.engineCc.toString() else "") }
    var baselineText by rememberSaveable(formKey) {
        mutableStateOf(if (!creatingNew && saved.baselineKmPerLiter > 0) saved.baselineKmPerLiter.toString() else "")
    }
    var tankText by rememberSaveable(formKey) {
        mutableStateOf(if (!creatingNew && saved.tankCapacityL > 0) saved.tankCapacityL.toString() else "")
    }
    var powertrain by rememberSaveable(formKey) { mutableStateOf(if (creatingNew) POWERTRAIN_FUEL else saved.powertrain) }
    var batteryText by rememberSaveable(formKey) {
        mutableStateOf(if (!creatingNew && saved.batteryKwh > 0) saved.batteryKwh.toString() else "")
    }
    var kmPerKwhText by rememberSaveable(formKey) {
        mutableStateOf(if (!creatingNew && saved.baselineKmPerKwh > 0) saved.baselineKmPerKwh.toString() else "")
    }
    var btName by rememberSaveable(formKey) { mutableStateOf(if (creatingNew) "" else saved.bluetoothName) }
    var btAddress by rememberSaveable(formKey) { mutableStateOf(if (creatingNew) "" else saved.bluetoothAddress) }
    var showBtPicker by remember { mutableStateOf(false) }
    var btDenied by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val askBtPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        btDenied = !granted
        showBtPicker = granted
    }
    var tollRateText by rememberSaveable(formKey) {
        mutableStateOf(if (!creatingNew && saved.tollRatePerKmRp > 0) saved.tollRatePerKmRp.toString() else "")
    }
    var savedOnce by rememberSaveable { mutableStateOf(false) }

    val baseline = baselineText.replace(',', '.').toDoubleOrNull() ?: 0.0
    val tank = tankText.replace(',', '.').toDoubleOrNull() ?: 0.0
    val year = yearText.toIntOrNull() ?: 0
    val cc = ccText.toIntOrNull() ?: 0
    val tollRate = tollRateText.toLongOrNull() ?: 0L
    val electric = powertrain == POWERTRAIN_ELECTRIC
    val battery = batteryText.replace(',', '.').toDoubleOrNull() ?: 0.0
    val kmPerKwh = kmPerKwhText.replace(',', '.').toDoubleOrNull() ?: 0.0
    val valid = carType.trim().isNotEmpty() && if (electric) kmPerKwh in 1.0..20.0 else baseline in 1.0..100.0

    fun decimalInput(input: String): String {
        var clean = input.filter { it.isDigit() || it == ',' || it == '.' }.take(6)
        val firstSep = clean.indexOfFirst { it == ',' || it == '.' }
        if (firstSep >= 0) {
            clean = clean.substring(0, firstSep + 1) + clean.substring(firstSep + 1).filter { it.isDigit() }
        }
        return clean
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(
                icon = Icons.Rounded.ArrowBack,
                contentDescription = "Kembali",
                onClick = onBack,
            )
            Spacer(Modifier.width(12.dp))
            Kicker("Profil kendaraan")
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Profil mobil",
            style = MaterialTheme.typography.displaySmall.copy(fontFamily = Lora, fontWeight = FontWeight.Bold),
            color = colors.onBackground,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Dipakai untuk menghitung pemakaian bensin atau listrik otomatis. Angka pabrikan hanya titik awal; setiap pengisian berikutnya membuat analisa makin akurat.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            profiles.forEachIndexed { index, p ->
                val selected = !creatingNew && p.id == saved.id
                FilterChip(
                    selected = selected,
                    onClick = {
                        creatingNew = false
                        savedOnce = false
                        vm.selectVehicle(p.id)
                    },
                    label = {
                        Text(
                            text = p.name.ifBlank { p.carType.ifBlank { "Kendaraan ${index + 1}" } },
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (p.isElectric) Icons.Rounded.ElectricCar else Icons.Rounded.DirectionsCar,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            }
            FilterChip(
                selected = creatingNew,
                onClick = {
                    creatingNew = true
                    savedOnce = false
                },
                label = { Text("+ Tambah kendaraan", style = MaterialTheme.typography.labelMedium) },
            )
        }
        Spacer(Modifier.height(10.dp))

        PaperCard(contentPadding = 18.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(extras.tealSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (electric) Icons.Rounded.ElectricCar else Icons.Rounded.DirectionsCar,
                        contentDescription = null,
                        tint = extras.teal,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = when {
                            creatingNew -> "Kendaraan baru"
                            saved.isComplete -> "Profil tersimpan"
                            else -> "Lengkapi profil mobil"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                    )
                    Text(
                        text = when {
                            creatingNew -> "Isi data kendaraan lalu simpan — otomatis jadi kendaraan aktif"
                            saved.isComplete && saved.isElectric -> "${saved.carType} · Listrik" +
                                if (saved.batteryKwh > 0) " · ${formatKwh(saved.batteryKwh)}" else ""
                            saved.isComplete -> "${saved.carType} · ${saved.fuelType} · ${saved.transmission}"
                            else -> "Wajib: tipe mobil & konsumsi acuan"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            JejakTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                placeholder = "Contoh: Mobil harian",
                label = "Nama mobil (opsional)",
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            JejakTextField(
                value = carType,
                onValueChange = { carType = it.take(60) },
                placeholder = if (electric) "Contoh: Hyundai Ioniq 5" else "Contoh: Toyota Avanza 1.5 G",
                label = "Merek & tipe mobil (wajib)",
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Text("Penggerak", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = !electric,
                    onClick = { powertrain = POWERTRAIN_FUEL },
                    label = { Text("Bensin / diesel", style = MaterialTheme.typography.labelMedium) },
                    leadingIcon = { Icon(Icons.Rounded.LocalGasStation, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
                FilterChip(
                    selected = electric,
                    onClick = { powertrain = POWERTRAIN_ELECTRIC },
                    label = { Text("Listrik", style = MaterialTheme.typography.labelMedium) },
                    leadingIcon = { Icon(Icons.Rounded.EvStation, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                JejakTextField(
                    value = yearText,
                    onValueChange = { yearText = it.filter { ch -> ch.isDigit() }.take(4) },
                    placeholder = "2022",
                    label = "Tahun",
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f),
                )
                if (electric) {
                    JejakTextField(
                        value = batteryText,
                        onValueChange = { batteryText = decimalInput(it) },
                        placeholder = "Contoh: 58",
                        label = "Baterai (kWh)",
                        keyboardType = KeyboardType.Decimal,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    JejakTextField(
                        value = ccText,
                        onValueChange = { ccText = it.filter { ch -> ch.isDigit() }.take(5) },
                        placeholder = "1500",
                        label = "Kapasitas mesin (cc)",
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (electric) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Kapasitas baterai terpakai (opsional) — untuk estimasi jarak baterai penuh dan hitung dari % baterai.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                JejakTextField(
                    value = kmPerKwhText,
                    onValueChange = { kmPerKwhText = decimalInput(it) },
                    placeholder = "Contoh: 6,5",
                    label = "Konsumsi acuan (km/kWh) — wajib",
                    keyboardType = KeyboardType.Decimal,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Lihat di layar mobil atau aplikasinya. Jika tertulis kWh/100 km, hitung 100 ÷ angka itu (mis. 15 kWh/100 km = 6,7 km/kWh). Akan dikoreksi oleh data isi daya asli.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            if (!electric) {
            Spacer(Modifier.height(12.dp))
            Text("Jenis bahan bakar", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FUEL_TYPES.forEach { fuel ->
                    FilterChip(
                        selected = fuelType == fuel,
                        onClick = { fuelType = fuel },
                        label = { Text(fuel, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Transmisi", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TRANSMISSIONS.forEach { trx ->
                    FilterChip(
                        selected = transmission == trx,
                        onClick = { transmission = trx },
                        label = { Text(trx, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            JejakTextField(
                value = baselineText,
                onValueChange = { baselineText = decimalInput(it) },
                placeholder = "Contoh: 12,5",
                label = "Konsumsi acuan pabrikan (km/L) — wajib",
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Lihat di buku manual / layar MID mobil. Ini hanya perkiraan awal; akan dikoreksi oleh data pengisian asli.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            JejakTextField(
                value = tankText,
                onValueChange = { tankText = decimalInput(it) },
                placeholder = "Contoh: 45",
                label = "Kapasitas tangki (liter, opsional)",
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.fillMaxWidth(),
            )
            }
            Spacer(Modifier.height(10.dp))
            JejakTextField(
                value = tollRateText,
                onValueChange = { tollRateText = it.filter { ch -> ch.isDigit() }.take(6) },
                placeholder = "Contoh: 1200",
                label = "Tarif tol rata-rata (Rp/km, opsional)",
                keyboardType = KeyboardType.Number,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Ruas tol umum sudah punya tarif Gol I bawaan di Jejak. Tarif Rp/km ini hanya dipakai sebagai cadangan untuk ruas yang belum ada di katalog: total km di jalan tol × tarif ini.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            Text("Bluetooth mobil", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Bluetooth,
                    contentDescription = null,
                    tint = if (btAddress.isNotBlank()) extras.teal else colors.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = btName.ifBlank { btAddress }.ifBlank { "Belum ditautkan" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (btAddress.isNotBlank()) colors.onSurface else colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (btAddress.isNotBlank()) {
                    TextButton(onClick = {
                        btName = ""
                        btAddress = ""
                    }) {
                        Text("Lepas", style = MaterialTheme.typography.labelMedium, color = extras.coral)
                    }
                }
                TextButton(onClick = {
                    val perm = CarBluetooth.permission
                    if (perm == null || CarBluetooth.hasPermission(context)) showBtPicker = true else askBtPermission.launch(perm)
                }) {
                    Text(if (btAddress.isBlank()) "Pilih" else "Ganti", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                }
            }
            Text(
                text = if (btDenied) {
                    "Izin Perangkat terdekat ditolak. Aktifkan di Pengaturan → Aplikasi → Jejak → Izin agar mobil bisa dipilih otomatis."
                } else {
                    "Saat HP tersambung ke Bluetooth mobil ini, Jejak otomatis memilih mobil ini dan mencatat perjalanan untuknya. Tautkan Bluetooth di setiap mobil."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (btDenied) extras.coral else colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            JejakButton(
                text = "Simpan profil",
                onClick = {
                    vm.saveCarProfile(
                        CarProfile(
                            id = if (creatingNew) "" else saved.id,
                            name = name.trim(),
                            carType = carType.trim(),
                            year = year,
                            powertrain = powertrain,
                            fuelType = if (electric) "Listrik" else fuelType,
                            transmission = if (electric) "Otomatis" else transmission,
                            engineCc = if (electric) 0 else cc,
                            baselineKmPerLiter = if (electric) 0.0 else baseline,
                            tankCapacityL = if (electric) 0.0 else tank,
                            tollRatePerKmRp = tollRate,
                            batteryKwh = if (electric) battery else 0.0,
                            baselineKmPerKwh = if (electric) kmPerKwh else 0.0,
                            bluetoothName = btName,
                            bluetoothAddress = btAddress,
                        )
                    )
                    creatingNew = false
                    savedOnce = true
                },
                enabled = valid,
                icon = if (electric) Icons.Rounded.ElectricCar else Icons.Rounded.DirectionsCar,
                modifier = Modifier.fillMaxWidth(),
            )
            if (savedOnce && valid) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (electric) {
                        "Profil tersimpan. Data isi daya berikutnya akan memperbarui analisa."
                    } else {
                        "Profil tersimpan. Data pengisian bensin berikutnya akan memperbarui analisa."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = extras.teal,
                )
            }
            if (!creatingNew && profiles.size > 1) {
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    TextButton(onClick = {
                        vm.deleteVehicle(saved.id)
                        savedOnce = false
                    }) {
                        Text("Hapus kendaraan ini", style = MaterialTheme.typography.labelMedium, color = extras.coral)
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        PaperCard(contentPadding = 18.dp) {
            Kicker("Cara analisa bekerja")
            Spacer(Modifier.height(8.dp))
            if (electric) {
                AnalysisStep("1", "Profil", "Konsumsi acuan (km/kWh) jadi perkiraan pertama dengan keyakinan awal rendah.")
                AnalysisStep("2", "Catat isi daya asli", "Setiap charging, masukkan nominal, kWh dari charger atau % baterai sebelum & sesudah, dan odometer (opsional) di Uang → Energi.")
                AnalysisStep("3", "Dianalisa ulang", "Jarak sejak isi daya sebelumnya (odometer atau perjalanan mobil ini) ÷ energi terpakai = konsumsi nyata. Perkiraan diperbarui berbobot.")
            } else {
                AnalysisStep("1", "Profil", "Konsumsi acuan pabrikan (km/L) jadi perkiraan pertama dengan keyakinan awal rendah.")
                AnalysisStep("2", "Catat isi bensin asli", "Setiap isi bensin, masukkan nominal, liter sebenarnya, dan odometer (opsional) di Uang → Bensin.")
                AnalysisStep("3", "Dianalisa ulang", "Jarak sejak isi sebelumnya (odometer atau perjalanan Android Auto) ÷ liter = konsumsi nyata. Perkiraan diperbarui berbobot.")
            }
            AnalysisStep("4", "Makin akurat", "Setiap sampel baru menambah bobot data nyata dan menurunkan pengaruh angka pabrikan — akurasi naik tiap pengisian.")
        }
        Spacer(Modifier.height(27.dp))
        Text(
            text = "Semua data profil & analisa disimpan di HP ini.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(28.dp))
    }

    if (showBtPicker) {
        val devices = remember { CarBluetooth.pairedDevices(context) }
        AlertDialog(
            onDismissRequest = { showBtPicker = false },
            containerColor = colors.surface,
            title = { Text("Pilih Bluetooth mobil", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (devices.isEmpty()) {
                        Text(
                            text = "Belum ada perangkat Bluetooth yang tersandingkan. Sandingkan HP dengan mobil lewat Pengaturan → Koneksi → Bluetooth, lalu coba lagi.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    devices.forEach { d ->
                        val owner = profiles.firstOrNull {
                            it.id != saved.id && it.bluetoothAddress.equals(d.address, ignoreCase = true)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    btName = d.name
                                    btAddress = d.address
                                    showBtPicker = false
                                }
                                .padding(horizontal = 6.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bluetooth,
                                contentDescription = null,
                                tint = if (d.address.equals(btAddress, ignoreCase = true)) extras.teal else colors.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(d.name, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                                if (owner != null) {
                                    Text(
                                        text = "Sekarang tertaut ke ${owner.label} · akan dipindah ke mobil ini",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBtPicker = false }) {
                    Text("Tutup", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                }
            },
        )
    }
}

@Composable
private fun AnalysisStep(number: String, title: String, text: String) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    Row(modifier = Modifier.padding(vertical = 5.dp)) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(extras.tealSoft),
            contentAlignment = Alignment.Center,
        ) {
            Text(number, style = MaterialTheme.typography.labelSmall, color = extras.teal)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
            Text(text, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

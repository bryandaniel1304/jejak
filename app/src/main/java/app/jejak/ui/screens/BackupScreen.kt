package app.jejak.ui.screens

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jejak.data.BackupManager
import app.jejak.data.formatRp
import app.jejak.ui.components.JejakButton
import app.jejak.ui.components.JejakButtonVariant
import app.jejak.ui.components.JejakDivider
import app.jejak.ui.components.Kicker
import app.jejak.ui.components.PaperCard
import app.jejak.ui.components.RoundIconButton
import app.jejak.ui.components.StatBlock
import app.jejak.ui.theme.LocalJejakColors
import app.jejak.ui.theme.Lora
import app.jejak.viewmodel.JejakViewModel

/**
 * Backup / restore & export. The .zip contains a restorable JSON backup plus
 * CSV files (trips, Bensin, Flazz) and a plain-text summary report.
 */
@Composable
fun BackupScreen(vm: JejakViewModel, onBack: () -> Unit) {
    val trips by vm.trips.collectAsStateWithLifecycle()
    val expenses by vm.expenses.collectAsStateWithLifecycle()
    val flazz by vm.flazz.collectAsStateWithLifecycle()
    val scans by vm.flazzScans.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    val context = LocalContext.current

    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BackupManager.MIME_ZIP),
    ) { uri ->
        if (uri != null) {
            runCatching {
                val bundle = vm.exportData()
                val bytes = BackupManager.buildZip(bundle)
                val out = context.contentResolver.openOutputStream(uri) ?: error("tidak bisa membuka file tujuan")
                out.use { it.write(bytes) }
                "Backup tersimpan (${bytes.size / 1024} KB): ${bundle.trips.size} perjalanan, ${bundle.expenses.count { e -> !e.fromFlazz }} catatan bensin, ${bundle.flazz.size} transaksi Flazz."
            }.onSuccess {
                status = it
                error = null
            }.onFailure {
                error = "Gagal membuat backup: ${it.message ?: "kesalahan tidak diketahui"}"
                status = null
            }
        }
    }

    val openLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("file kosong")
                val bundle = BackupManager.parseBackup(bytes) ?: error("format backup tidak dikenali")
                vm.restoreData(bundle)
                "Data dipulihkan: ${bundle.trips.size} perjalanan, ${bundle.expenses.count { e -> !e.fromFlazz }} catatan bensin, ${bundle.flazz.size} transaksi Flazz, ${bundle.flazzScans.size} scan kartu."
            }.onSuccess {
                status = it
                error = null
            }.onFailure {
                error = "Gagal memulihkan: ${it.message ?: "file bukan backup Jejak"}"
                status = null
            }
        }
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
            Kicker("Backup & ekspor")
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Backup & ekspor",
            style = MaterialTheme.typography.displaySmall.copy(fontFamily = Lora, fontWeight = FontWeight.Bold),
            color = colors.onBackground,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Simpan seluruh catatan Jejak ke satu file .zip, atau pulihkan dari file backup. Tidak ada data yang dikirim ke server.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))

        PaperCard(contentPadding = 18.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatBlock(
                    value = trips.size.toString(),
                    label = "Perjalanan",
                    modifier = Modifier.weight(1f),
                    valueColor = colors.primary,
                )
                StatBlock(
                    value = expenses.count { !it.fromFlazz }.toString(),
                    label = "Catatan bensin",
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatBlock(
                    value = flazz.size.toString(),
                    label = "Transaksi Flazz",
                    modifier = Modifier.weight(1f),
                )
                StatBlock(
                    value = scans.size.toString(),
                    label = "Scan kartu NFC",
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(12.dp))
            JejakDivider()
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Flazz ${app.jejak.data.FlazzCards.all(flazz, trips, profiles).joinToString(", ") { it.text }} · Profil mobil: ${profile.carType.ifBlank { "belum diisi" }}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(16.dp))
        PaperCard(contentPadding = 18.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(extras.tealSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Backup, contentDescription = null, tint = extras.teal, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Buat backup", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                    Text(
                        "File .zip berisi backup JSON (bisa dipulihkan) + CSV perjalanan, bensin, Flazz, dan ringkasan teks.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            JejakButton(
                text = "Simpan backup (.zip)",
                onClick = {
                    error = null
                    saveLauncher.launch(BackupManager.backupFileName())
                },
                icon = Icons.Rounded.Backup,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(14.dp))
        PaperCard(contentPadding = 18.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Restore, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Pulihkan dari backup", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                    Text(
                        "Pilih file jejak-backup-*.zip. Semua data saat ini akan diganti dengan isi backup.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            JejakButton(
                text = "Pilih file backup",
                onClick = {
                    error = null
                    openLauncher.launch(arrayOf("application/zip", "application/json", "*/*"))
                },
                icon = Icons.Rounded.Restore,
                variant = JejakButtonVariant.Tonal,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (status != null) {
            Spacer(Modifier.height(12.dp))
            Text(status!!, style = MaterialTheme.typography.bodySmall, color = extras.teal)
        }
        if (error != null) {
            Spacer(Modifier.height(12.dp))
            Text(error!!, style = MaterialTheme.typography.bodySmall, color = extras.coral)
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "Isi ZIP: jejak-backup.json (untuk dipulihkan) · perjalanan.csv · bensin.csv · flazz.csv · ringkasan.txt. Perjalanan yang sedang berlangsung tidak ikut dibackup dan akan dihentikan saat restore.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(28.dp))
    }
}

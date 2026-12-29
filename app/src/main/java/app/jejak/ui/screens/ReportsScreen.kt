package app.jejak.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jejak.data.BackupBundle
import app.jejak.data.TRIP_TAGS
import app.jejak.data.PeriodSummary
import app.jejak.data.Report
import app.jejak.data.ReportGenerator
import app.jejak.data.reimburseTotal
import app.jejak.data.formatDistance
import app.jejak.data.formatDuration
import app.jejak.data.formatKmPerKwh
import app.jejak.data.formatKmPerLiter
import app.jejak.data.formatRp
import app.jejak.service.ReportNotifier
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
import kotlin.math.roundToLong

@Composable
fun ReportsScreen(vm: JejakViewModel, onBack: () -> Unit) {
    val trips by vm.trips.collectAsStateWithLifecycle()
    val expenses by vm.expenses.collectAsStateWithLifecycle()
    val flazz by vm.flazz.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val scans by vm.flazzScans.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(0) }
    var tagFilter by rememberSaveable { mutableStateOf("") }

    val now = remember(trips, expenses, flazz) { System.currentTimeMillis() }
    val tagTrips = remember(trips, tagFilter) {
        if (tagFilter.isBlank()) trips else trips.filter { it.tag.equals(tagFilter, ignoreCase = true) }
    }
    val tagCost = remember(tagFilter, tagTrips, expenses) { reimburseTotal(expenses, tagTrips, tagFilter) }
    val report: Report = remember(tab, tagTrips, expenses, flazz, profile, scans, now) {
        val bundle = BackupBundle(
            exportedAt = now,
            trips = tagTrips,
            expenses = expenses,
            flazz = flazz,
            profile = profile,
            flazzScans = scans,
        )
        if (tab == 0) ReportGenerator.weekly(bundle, now) else ReportGenerator.monthly(bundle, now)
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
            Kicker("Laporan & insight")
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = "Laporan",
            style = MaterialTheme.typography.displaySmall.copy(fontFamily = Lora, fontWeight = FontWeight.Bold),
            color = colors.onBackground,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Dihitung dari data asli perjalanan, bensin, dan Flazz. Notifikasi otomatis tiap Senin 08.00 & tanggal 1 pukul 08.00 WIB.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.surfaceContainerHigh)
                .padding(4.dp),
        ) {
            listOf("Mingguan (7 hari)", "Bulanan").forEachIndexed { index, label ->
                val sel = tab == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (sel) colors.surface else Color.Transparent)
                        .clickable { tab = index }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (sel) colors.onSurface else colors.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("") .plus(TRIP_TAGS).forEach { tag ->
                FilterChip(
                    selected = tagFilter == tag,
                    onClick = { tagFilter = tag },
                    label = { Text(if (tag.isBlank()) "Semua tag" else tag, style = MaterialTheme.typography.labelMedium) },
                )
            }
        }
        if (tagFilter.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            PaperCard(contentPadding = 14.dp, borderColor = extras.coral.copy(alpha = 0.35f)) {
                Kicker("Rekap reimburse · tag ${tagFilter}")
                Spacer(Modifier.height(4.dp))
                Text(
                    text = formatRp(tagCost),
                    style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Lora, fontWeight = FontWeight.SemiBold),
                    color = extras.coral,
                )
                Text(
                    text = "${tagTrips.size} perjalanan bertag $tagFilter · biaya bensin & Flazz yang dikaitkan ke perjalanan tersebut (sepanjang riwayat).",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        PaperCard(contentPadding = 18.dp) {
            Text(report.title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            Text(report.periodLabel, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatBlock(
                    value = formatDistance(report.current.distanceM),
                    label = "Jarak",
                    valueColor = colors.primary,
                    modifier = Modifier.weight(1f),
                )
                StatBlock(
                    value = formatDuration(report.current.durationMs),
                    label = "Waktu",
                    modifier = Modifier.weight(1f),
                )
                StatBlock(
                    value = report.current.tripCount.toString(),
                    label = "Perjalanan",
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatBlock(
                    value = formatRp(report.current.energyCostRp),
                    label = if (report.current.chargeCostRp > 0L) "Bensin + listrik" else "Bensin",
                    valueColor = extras.coral,
                    modifier = Modifier.weight(1f),
                )
                val kml = report.current.measuredKmPerL
                StatBlock(
                    value = when {
                        kml != null -> if (report.current.electric) formatKmPerKwh(kml) else formatKmPerLiter(kml)
                        report.current.estimateKmPerL > 0 -> if (report.current.electric) {
                            formatKmPerKwh(report.current.estimateKmPerL)
                        } else {
                            formatKmPerLiter(report.current.estimateKmPerL)
                        }
                        else -> "—"
                    },
                    label = if (kml != null) "Konsumsi nyata" else "Estimasi konsumsi",
                    modifier = Modifier.weight(1.1f),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatBlock(
                    value = formatRp(report.current.flazzSpendRp),
                    label = "Tap Flazz",
                    modifier = Modifier.weight(1f),
                )
                StatBlock(
                    value = formatRp(report.current.tollSpendRp),
                    label = "Tol (Flazz)",
                    valueColor = extras.coral,
                    modifier = Modifier.weight(1f),
                )
                StatBlock(
                    value = formatRp(report.current.flazzBalanceRp),
                    label = "Saldo Flazz",
                    modifier = Modifier.weight(1.1f),
                )
            }
            Spacer(Modifier.height(12.dp))
            JejakDivider()
            Spacer(Modifier.height(10.dp))
            val c = report.current
            val p = report.previous
            Text(
                text = "Pembanding periode sebelumnya: jarak ${formatDistance(p.distanceM)}, " +
                    (if (p.chargeCostRp > 0L || c.chargeCostRp > 0L) "bensin + listrik ${formatRp(p.energyCostRp)}" else "bensin ${formatRp(p.fuelCostRp)}") +
                    ", tap Flazz ${formatRp(p.flazzSpendRp)}.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(14.dp))
        PaperCard(contentPadding = 18.dp) {
            Kicker("Insight otomatis")
            Spacer(Modifier.height(10.dp))
            if (report.insights.isEmpty()) {
                Text("Belum ada data untuk dianalisa.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            } else {
                report.insights.forEach { line ->
                    Row(
                        modifier = Modifier.padding(vertical = 5.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(colors.primary),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(line, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            JejakButton(
                text = "Bagikan laporan",
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "${report.title} · ${report.periodLabel}")
                        val extra = if (tagFilter.isNotBlank()) "\n\nRekap reimburse tag $tagFilter: ${formatRp(tagCost)} (${tagTrips.size} perjalanan)" else ""
                        putExtra(Intent.EXTRA_TEXT, report.shareText + extra)
                    }
                    runCatching { context.startActivity(Intent.createChooser(send, "Bagikan laporan Jejak")) }
                },
                icon = Icons.Rounded.Share,
                modifier = Modifier.weight(1f),
            )
            JejakButton(
                text = "Tes notifikasi",
                onClick = {
                    ReportNotifier.post(
                        context,
                        if (tab == 0) ReportNotifier.NOTIF_WEEKLY else ReportNotifier.NOTIF_MONTHLY,
                        "${report.title} Jejak · ${report.periodLabel}",
                        report.insights.take(4),
                    )
                },
                variant = JejakButtonVariant.Tonal,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(28.dp))
    }
}

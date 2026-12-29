package app.jejak.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jejak.data.Trip
import app.jejak.data.formatDayLabel
import app.jejak.data.formatDistance
import app.jejak.data.formatDuration
import app.jejak.data.formatRp
import app.jejak.data.startOfMonthMs
import app.jejak.data.startOfTodayMs
import app.jejak.data.tripCost
import app.jejak.ui.components.EmptyState
import app.jejak.ui.components.Kicker
import app.jejak.ui.components.PaperCard
import app.jejak.ui.components.StatBlock
import app.jejak.ui.components.TripCard
import app.jejak.ui.theme.Lora
import app.jejak.viewmodel.JejakViewModel

private enum class TripPeriod(val label: String) {
    All("Semua"),
    Today("Hari ini"),
    Week("7 hari"),
    Month("Bulan ini"),
}

@Composable
fun TripsScreen(
    vm: JejakViewModel,
    bottomInset: Dp,
    onOpenTrip: (String) -> Unit,
    onOpenMap: () -> Unit,
) {
    val trips by vm.trips.collectAsStateWithLifecycle()
    val expenses by vm.expenses.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    var period by rememberSaveable { mutableStateOf(TripPeriod.All) }

    val now = System.currentTimeMillis()
    val threshold = when (period) {
        TripPeriod.All -> 0L
        TripPeriod.Today -> startOfTodayMs(now)
        TripPeriod.Week -> now - 7L * 86_400_000L
        TripPeriod.Month -> startOfMonthMs(now)
    }
    val filtered = trips.filter { it.startedAt >= threshold }
    val grouped = filtered.groupBy { formatDayLabel(it.startedAt) }
    val totalDistance = filtered.sumOf { it.distanceM }
    val totalDuration = filtered.sumOf { it.durationMs }
    val totalSpend = filtered.sumOf { trip -> tripCost(expenses, trip.id) }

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
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "trips-header") {
            Column(Modifier.padding(top = 6.dp)) {
                Kicker("Semua jejakmu")
                Text(
                    text = "Riwayat",
                    style = MaterialTheme.typography.displayMedium.copy(fontFamily = Lora, fontWeight = FontWeight.Bold),
                    color = colors.onBackground,
                )
            }
        }

        item(key = "trips-summary") {
            PaperCard(contentPadding = 18.dp) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatBlock(
                        value = formatDistance(totalDistance),
                        label = "Total jarak",
                        modifier = Modifier.weight(1f),
                        valueColor = colors.primary,
                    )
                    StatBlock(
                        value = formatDuration(totalDuration),
                        label = "Total waktu",
                        modifier = Modifier.weight(1f),
                    )
                    StatBlock(
                        value = formatRp(totalSpend),
                        label = "Biaya terkait",
                        modifier = Modifier.weight(1.2f),
                    )
                }
            }
        }

        item(key = "trips-filter") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TripPeriod.entries.forEach { p ->
                    FilterChip(
                        selected = period == p,
                        onClick = { period = p },
                        label = { Text(p.label, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "trips-empty") {
                EmptyState(
                    icon = Icons.Rounded.Route,
                    title = if (trips.isEmpty()) "Belum ada perjalanan" else "Tidak ada di periode ini",
                    message = if (trips.isEmpty()) {
                        "Tekan “Mulai sekarang” di Beranda sebelum berangkat. Jejak merekam rute, jarak, dan kecepatan asli dari GPS HP-mu."
                    } else {
                        "Coba pilih periode lain untuk melihat perjalananmu."
                    },
                    actionText = if (trips.isEmpty()) "Buka peta" else null,
                    onAction = if (trips.isEmpty()) onOpenMap else null,
                )
            }
        } else {
            grouped.forEach { (day, items) ->
                item(key = "tripday-$day") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = day,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = formatDistance(items.sumOf { it.distanceM }),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                items(items.size, key = { i -> "trip-${items[i].id}" }) { i ->
                    val trip: Trip = items[i]
                    TripCard(trip = trip, onClick = { onOpenTrip(trip.id) })
                }
            }
            item(key = "trips-footer") {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Jarak dihitung dari titik GPS asli (garis lurus antar-titik, noise difilter).",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

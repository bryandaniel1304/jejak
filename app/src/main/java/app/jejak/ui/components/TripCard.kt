package app.jejak.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.jejak.data.Trip
import app.jejak.data.formatDayLabel
import app.jejak.data.formatDistance
import app.jejak.data.formatDuration
import app.jejak.data.formatTime
import app.jejak.ui.theme.LocalJejakColors
import app.jejak.ui.theme.Lora

/** Short place label from a Nominatim string: "Monumen Nasional, Gambir, …" → "Monumen Nasional". */
fun shortPlace(name: String?): String? =
    name?.substringBefore(",")?.trim()?.takeIf { it.isNotEmpty() }

/** "Lemo → Monumen Nasional" style title with honest fallbacks. */
fun tripRouteTitle(trip: Trip): String {
    val from = shortPlace(trip.startName)
    val to = shortPlace(trip.endName)
    val dest = shortPlace(trip.destinationName)
    val a = from ?: "Titik awal"
    return when {
        to != null && to != from -> "$a → $to"
        dest != null && dest != from && dest != to -> "$a → $dest"
        from != null && to != null && from == to -> "Sekitar $from"
        from != null -> "Dari $from"
        dest != null -> "Ke $dest"
        else -> "Perjalanan"
    }
}

@Composable
fun TripCard(
    trip: Trip,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    PaperCard(
        modifier = modifier,
        onClick = onClick,
        contentPadding = 16.dp,
        borderColor = if (highlighted) colors.primary.copy(alpha = 0.45f) else colors.outlineVariant,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(if (highlighted) colors.primaryContainer else colors.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Route,
                    contentDescription = null,
                    tint = if (highlighted) colors.onPrimaryContainer else extras.teal,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tripRouteTitle(trip),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(2.dp))
                Text(
                    text = "${formatDayLabel(trip.startedAt)} · ${formatTime(trip.startedAt)}–${formatTime(trip.endedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatDistance(trip.distanceM),
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = Lora),
                    color = colors.primary,
                    maxLines = 1,
                )
                Text(
                    text = formatDuration(trip.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

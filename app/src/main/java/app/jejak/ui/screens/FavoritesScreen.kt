package app.jejak.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jejak.data.FavoritePlace
import app.jejak.ui.components.JejakButton
import app.jejak.ui.components.Kicker
import app.jejak.ui.components.PaperCard
import app.jejak.ui.components.RoundIconButton
import app.jejak.ui.theme.LocalJejakColors
import app.jejak.ui.theme.Lora
import app.jejak.viewmodel.JejakViewModel

@Composable
fun FavoritesScreen(vm: JejakViewModel, onBack: () -> Unit, onOpenMap: () -> Unit) {
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current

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
            RoundIconButton(icon = Icons.Rounded.ArrowBack, contentDescription = "Kembali", onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Kicker("Tujuan favorit")
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Tujuan favorit",
            style = MaterialTheme.typography.displaySmall.copy(fontFamily = Lora, fontWeight = FontWeight.Bold),
            color = colors.onBackground,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Simpan tempat yang sering dituju (Rumah, Kantor, SPBU langganan, parkir) untuk rute sekali ketuk. Tambah dari Peta: cari tujuan → di layar rute tekan ikon bintang.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))

        if (favorites.isEmpty()) {
            PaperCard(contentPadding = 18.dp) {
                Text("Belum ada tujuan favorit", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Cari tempat di Peta lalu tekan ikon bintang di ringkasan rute. Nanti tempat itu muncul di Beranda untuk rute satu ketuk.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                JejakButton(text = "Buka peta", onClick = onOpenMap, modifier = Modifier.fillMaxWidth())
            }
        } else {
            favorites.forEach { fav ->
                FavoriteRow(
                    fav = fav,
                    onRoute = {
                        vm.routeToFavorite(fav)
                        onOpenMap()
                    },
                    onDelete = { vm.removeFavorite(fav.id) },
                )
                Spacer(Modifier.height(10.dp))
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun FavoriteRow(fav: FavoritePlace, onRoute: () -> Unit, onDelete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val extras = LocalJejakColors.current
    PaperCard(contentPadding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(fav.name, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, maxLines = 1)
                if (fav.address.isNotBlank()) {
                    Text(fav.address, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2)
                }
                Spacer(Modifier.height(8.dp))
                JejakButton(text = "Rute ke sini", onClick = onRoute, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.width(10.dp))
            RoundIconButton(
                icon = Icons.Rounded.Delete,
                contentDescription = "Hapus ${fav.name} dari favorit",
                onClick = onDelete,
                containerColor = extras.coralSoft,
                tint = extras.coral,
                borderColor = extras.coral.copy(alpha = 0.3f),
            )
        }
    }
}

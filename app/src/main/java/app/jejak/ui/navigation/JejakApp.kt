package app.jejak.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.jejak.ui.screens.BackupScreen
import app.jejak.ui.screens.FavoritesScreen
import app.jejak.ui.screens.HomeScreen
import app.jejak.ui.screens.MapScreen
import app.jejak.ui.screens.ProfileScreen
import app.jejak.ui.screens.ReportsScreen
import app.jejak.ui.screens.MoneyScreen
import app.jejak.ui.screens.TripDetailScreen
import app.jejak.ui.screens.TripsScreen
import app.jejak.viewmodel.JejakViewModel

data class TopDestination(val route: String, val label: String, val icon: ImageVector)

val TopDestinations = listOf(
    TopDestination("home", "Beranda", Icons.Rounded.Home),
    TopDestination("map", "Peta", Icons.Rounded.Map),
    TopDestination("money", "Uang", Icons.Rounded.AccountBalanceWallet),
    TopDestination("trips", "Riwayat", Icons.Rounded.Route),
)

@Composable
fun JejakApp(vm: JejakViewModel = viewModel()) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBar = TopDestinations.any { it.route == currentRoute }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBar) {
                JejakBottomBar(
                    currentRoute = currentRoute,
                    onSelect = { route -> navController.navigateTop(route) },
                )
            }
        },
    ) { padding ->
        val bottomInset: Dp = padding.calculateBottomPadding()
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.fillMaxSize(),
        ) {
            composable("home") {
                HomeScreen(
                    vm = vm,
                    bottomInset = bottomInset,
                    onOpenMap = { navController.navigateTop("map") },
                    onOpenMoney = { navController.navigateTop("money") },
                    onOpenTrips = { navController.navigateTop("trips") },
                    onOpenTrip = { id -> navController.navigate("trip/$id") },
                    onOpenProfile = { navController.navigate("profile") },
                    onOpenBackup = { navController.navigate("backup") },
                    onOpenReports = { navController.navigate("reports") },
                    onOpenFavorites = { navController.navigate("favorites") },
                )
            }
            composable("favorites") {
                FavoritesScreen(
                    vm = vm,
                    onBack = { navController.popBackStack() },
                    onOpenMap = { navController.navigateTop("map") },
                )
            }
            composable("reports") {
                ReportsScreen(
                    vm = vm,
                    onBack = { navController.popBackStack() },
                )
            }
            composable("backup") {
                BackupScreen(
                    vm = vm,
                    onBack = { navController.popBackStack() },
                )
            }
            composable("profile") {
                ProfileScreen(
                    vm = vm,
                    onBack = { navController.popBackStack() },
                )
            }
            composable("map") {
                MapScreen(
                    vm = vm,
                    bottomInset = bottomInset,
                )
            }
            composable("money") {
                MoneyScreen(vm = vm, bottomInset = bottomInset, onOpenProfile = { navController.navigate("profile") })
            }
            composable("trips") {
                TripsScreen(
                    vm = vm,
                    bottomInset = bottomInset,
                    onOpenTrip = { id -> navController.navigate("trip/$id") },
                    onOpenMap = { navController.navigateTop("map") },
                )
            }
            composable(
                route = "trip/{id}",
                arguments = listOf(navArgument("id") { type = NavType.StringType }),
            ) { entry ->
                TripDetailScreen(
                    vm = vm,
                    tripId = entry.arguments?.getString("id").orEmpty(),
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}

private fun NavHostController.navigateTop(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun JejakBottomBar(currentRoute: String?, onSelect: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.surface)
                .border(1.dp, colors.outlineVariant, shape)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TopDestinations.forEach { dest ->
                val selected = currentRoute == dest.route
                val tint by animateColorAsState(
                    targetValue = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    label = "navTint",
                )
                val pillColor by animateColorAsState(
                    targetValue = if (selected) colors.primaryContainer else Color.Transparent,
                    label = "navPill",
                )
                val lift by animateDpAsState(if (selected) 0.dp else 0.dp, label = "navLift")
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(pillColor)
                        .semantics { this.selected = selected }
                        .clickable(role = Role.Tab) { onSelect(dest.route) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Spacer(Modifier.height(lift))
                    Icon(
                        imageVector = dest.icon,
                        contentDescription = dest.label,
                        tint = tint,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = dest.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = tint,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

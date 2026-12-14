package com.curbspot.app.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.ui.favorites.FavoritesScreen
import com.curbspot.app.ui.history.HistoryScreen
import com.curbspot.app.ui.parkhere.ParkHereScreen
import com.curbspot.app.ui.search.SearchScreen
import com.curbspot.app.ui.settings.SettingsScreen
import com.curbspot.app.ui.spot.SpotDetailsScreen
import com.curbspot.app.ui.stats.AreaStatsScreen
import com.curbspot.app.ui.vehicle.VehicleScreen

object Routes {
    const val SEARCH = "search"
    const val PARK = "park?segmentId={segmentId}&historyId={historyId}&label={label}"
    const val HISTORY = "history"
    const val FAVORITES = "favorites"
    const val VEHICLE = "vehicle"
    const val SETTINGS = "settings"
    const val SPOT = "spot?segmentId={segmentId}&label={label}"
    const val STATS = "stats?cityId={cityId}&lat={lat}&lng={lng}&street={street}"

    private fun query(base: String, vararg args: Pair<String, String?>): String {
        val text = args.filter { it.second != null }
            .joinToString("&") { "${it.first}=${Uri.encode(it.second)}" }
        return if (text.isEmpty()) base else "$base?$text"
    }

    fun park(segmentId: String? = null, historyId: Long? = null, label: String? = null) =
        query("park", "segmentId" to segmentId, "historyId" to historyId?.toString(), "label" to label)

    fun spot(segmentId: String, label: String? = null) =
        query("spot", "segmentId" to segmentId, "label" to label)

    fun stats(cityId: String, point: GeoPoint, street: String?) = query(
        "stats",
        "cityId" to cityId,
        "lat" to point.lat.toString(),
        "lng" to point.lng.toString(),
        "street" to street,
    )
}

private data class Tab(val route: String, val target: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.SEARCH, Routes.SEARCH, "Search", Icons.Default.Search),
    Tab(Routes.PARK, "park", "Parking", Icons.Default.LocalParking),
    Tab(Routes.HISTORY, Routes.HISTORY, "History", Icons.Default.History),
    Tab(Routes.FAVORITES, Routes.FAVORITES, "Favorites", Icons.Default.Favorite),
    Tab(Routes.VEHICLE, Routes.VEHICLE, "Vehicle", Icons.Default.DirectionsCar),
)

private fun NavHostController.openTab(target: String) = navigate(target) {
    popUpTo(graph.findStartDestination().id)
    launchSingleTop = true
}

private fun optional(name: String) = navArgument(name) {
    type = NavType.StringType
    nullable = true
    defaultValue = null
}

@Composable
fun AppRoot(pendingRoute: String?, onRouteHandled: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route

    LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) {
            if (pendingRoute == Routes.SEARCH) {
                nav.openTab(pendingRoute)
            } else {
                nav.navigate(pendingRoute) { launchSingleTop = true }
            }
            onRouteHandled()
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = current == tab.route,
                        onClick = { nav.openTab(tab.target) },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.label, maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Routes.SEARCH,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            composable(Routes.SEARCH) {
                SearchScreen(
                    onOpenSpot = { id, label -> nav.navigate(Routes.spot(id, label)) },
                    onOpenStats = { city, point, street -> nav.navigate(Routes.stats(city, point, street)) },
                    onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                )
            }
            composable(
                Routes.PARK,
                arguments = listOf(optional("segmentId"), optional("historyId"), optional("label")),
            ) {
                ParkHereScreen(onFindSpot = { nav.openTab(Routes.SEARCH) })
            }
            composable(Routes.HISTORY) {
                HistoryScreen(
                    onParkAgain = { nav.navigate(Routes.park(historyId = it)) },
                )
            }
            composable(Routes.FAVORITES) {
                FavoritesScreen(
                    onOpenSpot = { id, label -> nav.navigate(Routes.spot(id, label)) },
                    onFindParking = { nav.openTab(Routes.SEARCH) },
                )
            }
            composable(Routes.VEHICLE) { VehicleScreen() }
            composable(Routes.SETTINGS) { SettingsScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.SPOT, arguments = listOf(optional("segmentId"), optional("label"))) {
                SpotDetailsScreen(
                    onBack = { nav.popBackStack() },
                    onParkHere = { id, label -> nav.navigate(Routes.park(segmentId = id, label = label)) },
                )
            }
            composable(
                Routes.STATS,
                arguments = listOf(optional("cityId"), optional("lat"), optional("lng"), optional("street")),
            ) {
                AreaStatsScreen(
                    onBack = { nav.popBackStack() },
                    onOpenSpot = { nav.navigate(Routes.spot(it)) },
                )
            }
        }
    }
}

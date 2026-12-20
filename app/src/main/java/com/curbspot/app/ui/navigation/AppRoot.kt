package com.curbspot.app.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.curbspot.app.ui.theme.AccentTheme
import com.curbspot.app.ui.theme.TabAccent
import com.curbspot.app.ui.theme.accentSet
import com.curbspot.app.ui.tour.TourArea
import com.curbspot.app.ui.tour.TourCard
import com.curbspot.app.ui.tour.tourAreaAt
import com.curbspot.app.ui.vehicle.VehicleScreen

object Routes {
    const val SEARCH = "search"
    const val PARK = "park?segmentId={segmentId}&historyId={historyId}&label={label}&lat={lat}&lng={lng}"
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

    fun park(
        segmentId: String? = null,
        historyId: Long? = null,
        label: String? = null,
        at: GeoPoint? = null,
    ) = query(
        "park",
        "segmentId" to segmentId,
        "historyId" to historyId?.toString(),
        "label" to label,
        "lat" to at?.lat?.toString(),
        "lng" to at?.lng?.toString(),
    )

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

private data class Tab(
    val route: String,
    val target: String,
    val label: String,
    val icon: ImageVector,
    val accent: TabAccent,
)

private val tabs = listOf(
    Tab(Routes.SEARCH, Routes.SEARCH, "Search", Icons.Default.Search, TabAccent.SEARCH),
    Tab(Routes.PARK, "park", "Parking", Icons.Default.LocalParking, TabAccent.PARKING),
    Tab(Routes.HISTORY, Routes.HISTORY, "History", Icons.Default.History, TabAccent.HISTORY),
    Tab(Routes.FAVORITES, Routes.FAVORITES, "Favorites", Icons.Default.Favorite, TabAccent.FAVORITES),
    Tab(Routes.VEHICLE, Routes.VEHICLE, "Vehicle", Icons.Default.DirectionsCar, TabAccent.VEHICLE),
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
fun AppRoot(
    pendingRoute: String?,
    onRouteHandled: () -> Unit,
    showTour: Boolean,
    onTourDone: () -> Unit,
) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    // Screens opened from a tab, such as spot details or settings, keep that tab's colour.
    var lastAccent by rememberSaveable { mutableStateOf(TabAccent.SEARCH) }
    val accent = tabs.firstOrNull { it.route == current }?.accent ?: lastAccent
    LaunchedEffect(accent) { lastAccent = accent }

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

    var tourStep by rememberSaveable { mutableIntStateOf(0) }
    // Each stop of the tour puts its own screen behind the card.
    // Waits for the first screen: navigating before the graph exists would crash.
    val ready = entry != null
    LaunchedEffect(showTour, tourStep, ready) {
        if (!showTour || !ready) return@LaunchedEffect
        when (tourAreaAt(tourStep)) {
            TourArea.SEARCH -> nav.openTab(Routes.SEARCH)
            TourArea.PARKING -> nav.openTab("park")
            TourArea.HISTORY -> nav.openTab(Routes.HISTORY)
            TourArea.FAVORITES -> nav.openTab(Routes.FAVORITES)
            TourArea.VEHICLE -> nav.openTab(Routes.VEHICLE)
            TourArea.SETTINGS -> nav.navigate(Routes.SETTINGS) { launchSingleTop = true }
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEach { tab ->
                    // Each tab lights up in its own colour.
                    val own = accentSet(tab.accent)
                    NavigationBarItem(
                        selected = current == tab.route,
                        onClick = { nav.openTab(tab.target) },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.label, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color(own.onContainer),
                            selectedTextColor = Color(own.primary),
                            indicatorColor = Color(own.container),
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            AccentTheme(accent) {
                NavHost(
                    navController = nav,
                    startDestination = Routes.SEARCH,
                ) {
                    composable(Routes.SEARCH) {
                        SearchScreen(
                            onOpenSpot = { id, label -> nav.navigate(Routes.spot(id, label)) },
                            onOpenStats = { city, point, street -> nav.navigate(Routes.stats(city, point, street)) },
                            onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                            onParkHere = { nav.navigate(Routes.park(at = it)) },
                        )
                    }
                    composable(
                        Routes.PARK,
                        arguments = listOf(
                            optional("segmentId"), optional("historyId"), optional("label"),
                            optional("lat"), optional("lng"),
                        ),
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
            if (showTour) {
                TourCard(
                    step = tourStep,
                    onStep = { tourStep = it },
                    onDone = {
                        onTourDone()
                        tourStep = 0
                        nav.openTab(Routes.SEARCH)
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

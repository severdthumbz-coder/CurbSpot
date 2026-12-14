package com.curbspot.app

import com.curbspot.app.ui.components.LocalTrafficDirections
import com.curbspot.app.domain.repository.TrafficDirectionRepository
import com.curbspot.app.ui.components.LocalVehicleType
import androidx.compose.runtime.CompositionLocalProvider
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.curbspot.app.background.AppNotifier
import com.curbspot.app.domain.ParkingSessionManager
import com.curbspot.app.domain.model.ThemeMode
import com.curbspot.app.domain.repository.FavoritesRepository
import com.curbspot.app.domain.repository.GeofenceController
import com.curbspot.app.domain.repository.SettingsRepository
import com.curbspot.app.ui.navigation.AppRoot
import com.curbspot.app.ui.navigation.Routes
import com.curbspot.app.ui.theme.CurbSpotTheme
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class MainViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val favorites: FavoritesRepository,
    private val geofences: GeofenceController,
    private val sessions: ParkingSessionManager,
) : ViewModel() {

    val themeMode = settings.settings.map { it.themeMode }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)

    val vehicleType = settings.settings.map { it.vehicleType }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Null until the setting has been read, so that the tour never flashes up. */
    val tourSeen = settings.settings.map { it.tourSeen }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun finishTour() {
        viewModelScope.launch { settings.setTourSeen(true) }
    }

    /** Permissions may have changed while we were away, so rebuild alarms and geofences. */
    fun onResume() {
        viewModelScope.launch {
            sessions.restore()
            geofences.sync(favorites.favorites.first(), settings.current().nearbyAlertsEnabled)
        }
    }
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    @Inject lateinit var traffic: TrafficDirectionRepository
    private var pendingRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) pendingRoute = routeFrom(intent)
        setContent {
            val mode by viewModel.themeMode.collectAsStateWithLifecycle()
            val dark = when (mode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.DAY -> false
                ThemeMode.NIGHT -> true
            }
            val vehicle by viewModel.vehicleType.collectAsStateWithLifecycle()
            val tourSeen by viewModel.tourSeen.collectAsStateWithLifecycle()
            CurbSpotTheme(dark) {
                CompositionLocalProvider(
                    LocalVehicleType provides vehicle,
                    LocalTrafficDirections provides traffic,
                ) {
                    AppRoot(
                        pendingRoute = pendingRoute,
                        onRouteHandled = { pendingRoute = null },
                        showTour = tourSeen == false,
                        onTourDone = viewModel::finishTour,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResume()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingRoute = routeFrom(intent)
    }

    private fun routeFrom(intent: Intent): String? {
        intent.getStringExtra(AppNotifier.PARKING_ROUTE_SEGMENT)?.let { return Routes.spot(it) }
        if (intent.hasExtra(EXTRA_OPEN_SEARCH)) return Routes.SEARCH
        return if (intent.getBooleanExtra(EXTRA_OPEN_PARKING, false)) Routes.park() else null
    }

    companion object {
        const val EXTRA_OPEN_PARKING = "open_parking"
        const val EXTRA_OPEN_SEARCH = "open_search"
    }
}

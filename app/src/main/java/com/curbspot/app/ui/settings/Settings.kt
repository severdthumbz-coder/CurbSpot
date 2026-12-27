package com.curbspot.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.curbspot.app.BuildConfig
import com.curbspot.app.data.repository.Borough
import com.curbspot.app.data.repository.BoroughDownloads
import com.curbspot.app.data.repository.Nyc311Key
import com.curbspot.app.domain.logic.KeyText
import com.curbspot.app.domain.ParkingSessionManager
import com.curbspot.app.domain.model.AppSettings
import com.curbspot.app.domain.model.ThemeMode
import com.curbspot.app.domain.repository.SettingsRepository
import com.curbspot.app.ui.components.ScreenBar
import com.curbspot.app.ui.components.Section
import com.curbspot.app.ui.components.formatMinutes
import com.curbspot.app.ui.permissions.ExactAlarmCard
import com.curbspot.app.ui.permissions.NearbyAlertPermissionCard
import com.curbspot.app.ui.permissions.NotificationPermissionCard
import com.curbspot.app.ui.permissions.rememberPermissionStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val sessions: ParkingSessionManager,
    private val downloads: BoroughDownloads,
    private val key311: Nyc311Key,
) : ViewModel() {

    val enteredKey = key311.entered.map { it.isNotBlank() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), key311.entered.value.isNotBlank())

    /** Saves the pasted key, or says what is wrong with it. */
    fun saveKey311(text: String): String? = when (val result = KeyText.check(text)) {
        is KeyText.Result.Ok -> {
            key311.set(result.key)
            null
        }
        is KeyText.Result.Bad -> result.reason
    }

    fun removeKey311() = key311.clear()

    val boroughs = downloads.states

    init {
        downloads.checkForNewerData()
    }

    fun download(borough: Borough) = downloads.download(borough)
    fun cancelDownload(borough: Borough) = downloads.cancel(borough)
    fun deleteDownload(borough: Borough) = downloads.delete(borough)

    val settings = repository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    /** The tour shows whenever it is marked unseen. */
    fun replayTour() {
        viewModelScope.launch { repository.setTourSeen(false) }
    }

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun setLeadTimes(cleaning: Int, expiry: Int) {
        viewModelScope.launch {
            repository.setLeadTimes(cleaning, expiry)
            sessions.restore()
        }
    }

    fun setNearbyAlerts(enabled: Boolean) {
        viewModelScope.launch { repository.setNearbyAlerts(enabled) }
    }

    fun setCarDevice(address: String?, name: String?) {
        viewModelScope.launch { repository.setCarDevice(address, name) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val boroughs by viewModel.boroughs.collectAsStateWithLifecycle()
    val enteredKey by viewModel.enteredKey.collectAsStateWithLifecycle()
    val (permissions, refresh) = rememberPermissionStatus()
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Settings", onBack)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section("Day/Night mode") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { viewModel.setTheme(mode) },
                            label = { Text(mode.label) },
                        )
                    }
                }
            }
            Section("Warn me before I have to move") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 60, 120, 720).forEach { minutes ->
                        FilterChip(
                            selected = settings.cleaningLeadMinutes == minutes,
                            onClick = { viewModel.setLeadTimes(minutes, settings.expiryLeadMinutes) },
                            label = { Text(formatMinutes(minutes)) },
                        )
                    }
                }
            }
            Section("Warn me before parking time ends") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 15, 30).forEach { minutes ->
                        FilterChip(
                            selected = settings.expiryLeadMinutes == minutes,
                            onClick = { viewModel.setLeadTimes(settings.cleaningLeadMinutes, minutes) },
                            label = { Text(formatMinutes(minutes)) },
                        )
                    }
                }
            }
            Section("Favorite nearby alerts") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = settings.nearbyAlertsEnabled,
                        onCheckedChange = viewModel::setNearbyAlerts,
                    )
                    Text("  Alert within one mile")
                }
            }
            CarBluetoothSection(settings, viewModel::setCarDevice)
            NotificationPermissionCard(permissions, refresh)
            if (settings.nearbyAlertsEnabled) NearbyAlertPermissionCard(permissions, refresh)
            ExactAlarmCard(permissions)
            DownloadedAreasSection(
                cityId = settings.cityId,
                states = boroughs,
                onDownload = viewModel::download,
                onCancel = viewModel::cancelDownload,
                onDelete = viewModel::deleteDownload,
            )
            NycKeySection(
                entered = enteredKey,
                builtIn = BuildConfig.NYC_311_API_KEY.isNotBlank(),
                onSave = viewModel::saveKey311,
                onRemove = viewModel::removeKey311,
            )
            Section("Guided tour") {
                OutlinedButton(onClick = viewModel::replayTour) { Text("Take the tour") }
            }
            Section("About the data") {
                Text(
                    "Real: New York curb rules from posted-sign data where a block is matched, fire hydrants, " +
                        "NYC DOT's street-cleaning holidays, New York one-way streets and Los Angeles meter " +
                        "sensors. Simulated: how full a curb is, other rules, construction, road details and " +
                        "zone IDs. " +
                        (if (!enteredKey && BuildConfig.NYC_311_API_KEY.isBlank()) {
                            "Snow and emergency suspensions are not checked (no NYC 311 key). "
                        } else {
                            "Snow and emergency suspensions come from NYC 311 when it can be reached. "
                        }) +
                        "Follow posted signs.",
                )
            }
            Section("App version") {
                Text("Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
            }
        }
    }
}

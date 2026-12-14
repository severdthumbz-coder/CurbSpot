package com.curbspot.app.ui.spot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.curbspot.app.domain.logic.CurbSchedule
import com.curbspot.app.domain.logic.Money
import com.curbspot.app.domain.model.Favorite
import com.curbspot.app.domain.model.StreetReport
import com.curbspot.app.domain.repository.FavoritesRepository
import com.curbspot.app.domain.repository.StreetRepository
import com.curbspot.app.ui.components.PostedRulesNote
import com.curbspot.app.ui.components.DemoDataNotice
import com.curbspot.app.ui.components.Loading
import com.curbspot.app.ui.components.ScreenBar
import com.curbspot.app.ui.components.Section
import com.curbspot.app.ui.components.UnverifiedSidesNote
import com.curbspot.app.ui.components.chanceLabel
import com.curbspot.app.ui.components.formatDateTime
import com.curbspot.app.ui.components.formatMinutes
import com.curbspot.app.ui.components.openInMaps
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class NextCleaning(val rule: String, val next: Instant?)

data class SpotState(
    val loading: Boolean = true,
    val report: StreetReport? = null,
    val address: String = "",
    val zone: ZoneId = ZoneId.systemDefault(),
    val cleaning: List<NextCleaning> = emptyList(),
    val favorite: Favorite? = null,
)

@HiltViewModel
class SpotViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val streets: StreetRepository,
    private val favorites: FavoritesRepository,
    private val clock: Clock,
) : ViewModel() {

    private val segmentId: String = savedState.get<String>("segmentId").orEmpty()
    private val label: String? = savedState["label"]
    private val loaded = MutableStateFlow(SpotState())

    val state = combine(loaded, favorites.favorites) { spot, saved ->
        spot.copy(favorite = saved.firstOrNull { it.segmentId == segmentId })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SpotState())

    init {
        viewModelScope.launch {
            val report = streets.report(segmentId)
            if (report == null) {
                loaded.value = SpotState(loading = false)
                return@launch
            }
            val segment = report.segment
            val zone = ZoneId.of(streets.city(segment.cityId).timeZoneId)
            val suspended = streets.suspendedDates(segment.cityId)
            loaded.value = SpotState(
                loading = false,
                report = report,
                address = label ?: segment.displayName,
                zone = zone,
                cleaning = segment.alternateSide.map { rule ->
                    NextCleaning(
                        "${rule.side.label}: ${CurbSchedule.describe(rule.window)}",
                        CurbSchedule.nextStartingAfter(listOf(rule.window), clock.instant(), zone, suspended)?.start,
                    )
                },
            )
        }
    }

    fun toggleFavorite() {
        val current = state.value
        val segment = current.report?.segment ?: return
        viewModelScope.launch {
            val existing = current.favorite
            if (existing != null) {
                favorites.remove(existing.id)
            } else {
                favorites.add(
                    Favorite(
                        segmentId = segment.id,
                        cityId = segment.cityId,
                        label = current.address,
                        location = segment.location,
                        createdAt = clock.instant(),
                    ),
                )
            }
        }
    }
}

@Composable
fun SpotDetailsScreen(
    onBack: () -> Unit,
    onParkHere: (String, String) -> Unit,
    viewModel: SpotViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Spot details", onBack) {
            if (state.report != null) {
                IconButton(onClick = viewModel::toggleFavorite) {
                    Icon(
                        if (state.favorite != null) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = if (state.favorite != null) "Remove favorite" else "Add favorite",
                    )
                }
            }
        }
        val report = state.report
        when {
            state.loading -> Loading()
            report == null -> Text("This spot is no longer available.", Modifier.padding(16.dp))
            else -> {
                if (report.estimate.isSimulated) DemoDataNotice(postedRules = report.segment.rulesArePosted)
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val segment = report.segment
                    Text(state.address, style = MaterialTheme.typography.titleLarge)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onParkHere(segment.id, state.address) }) { Text("Park Here") }
                        OutlinedButton(onClick = { openInMaps(context, segment.location, state.address) }) {
                            Text("Open in Maps")
                        }
                    }
                    Section("Availability") {
                        Text("About ${report.estimate.totalSpots} open spots, ${chanceLabel(report.estimate.probability)}")
                        report.estimate.sides.forEach { side ->
                            val note = side.blockedReason?.let { " ($it)" }.orEmpty()
                            Text("${side.side.label}: ${side.estimatedSpots} of ${side.spaces}$note")
                            Text(side.side.drivingHint, style = MaterialTheme.typography.bodySmall)
                        }
                        if (!segment.sidesVerified) UnverifiedSidesNote()
                        if (segment.rulesArePosted) PostedRulesNote(segment.hasUnreadSigns, segment.hydrants != null)
                        Text("Estimated ${formatDateTime(report.estimate.asOf, state.zone)}")
                    }
                    Section("Alternate-side parking") {
                        if (state.cleaning.isEmpty()) Text("No cleaning rule on file")
                        state.cleaning.forEach { cleaning ->
                            Text(cleaning.rule)
                            cleaning.next?.let {
                                Text(
                                    "Next: ${formatDateTime(it, state.zone)}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                    Section("Public parking") {
                        val meter = segment.publicParking
                        val hours = segment.curb.mapNotNull { it.meterHours }.minOrNull()
                        if (meter == null && hours != null) {
                            Text("The signs set a $hours hour limit. If there is a meter, it shows the rate and zone number.")
                        } else if (meter == null) {
                            Text("No metered zone on file")
                        } else {
                            Text("Parking Zone ID: ${meter.zoneId}")
                            Text("Rate: ${Money.format(meter.ratePerHourCents)} per hour")
                            meter.maxStayMinutes?.let { Text("Maximum stay: ${formatMinutes(it)}") }
                        }
                    }
                    Section("No standing and construction") {
                        if (segment.rulesArePosted) {
                            Text("See the signs below. Construction data is not connected.")
                        } else if (segment.restrictions.isEmpty() && segment.construction.isEmpty()) {
                            Text("None on file")
                        }
                        segment.restrictions.forEach {
                            val times = it.window?.let(CurbSchedule::describe) ?: "at all times"
                            Text("${it.side.label}: ${it.description}, $times")
                        }
                        segment.construction.forEach {
                            Text("${it.description} until ${it.endDate}: ${it.sides.joinToString { s -> s.label }}")
                        }
                    }
                    Section("School frontage") {
                        if (segment.schoolParking.isEmpty()) {
                            Text(if (segment.rulesArePosted) "See the signs below" else "No school on this block")
                        }
                        segment.schoolParking.forEach {
                            val answer = if (it.permitted) "parking permitted" else "parking not permitted"
                            Text("${it.schoolName} (${it.side.label}): $answer. ${it.condition}")
                        }
                    }
                    Section("Road") {
                        Text("Speed limit: ${segment.speedLimitMph} mph")
                        Text("Speed bumps: ${segment.speedBumps}")
                    }
                    Section("Signage") {
                        if (segment.signs.isEmpty()) Text("No signs on file")
                        segment.signs.forEach { Text("${it.side.label}: ${it.text}") }
                    }
                }
            }
        }
    }
}

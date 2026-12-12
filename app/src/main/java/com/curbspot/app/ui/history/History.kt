package com.curbspot.app.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.curbspot.app.domain.ParkingSessionManager
import com.curbspot.app.domain.logic.HistoryFilter
import com.curbspot.app.domain.logic.HistoryQuery
import com.curbspot.app.domain.logic.HistoryRange
import com.curbspot.app.domain.logic.HistorySort
import com.curbspot.app.domain.logic.Money
import com.curbspot.app.domain.logic.SpendPoint
import com.curbspot.app.domain.logic.SpendSummary
import com.curbspot.app.domain.model.City
import com.curbspot.app.domain.model.ParkingSession
import com.curbspot.app.domain.repository.SessionRepository
import com.curbspot.app.domain.repository.StreetRepository
import com.curbspot.app.ui.components.ScreenBar
import com.curbspot.app.ui.components.Section
import com.curbspot.app.ui.components.formatDateTime
import com.curbspot.app.ui.components.openInMaps
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HistoryState(
    val filter: HistoryFilter = HistoryFilter(),
    val sessions: List<ParkingSession> = emptyList(),
    val spend: SpendSummary = SpendSummary(0, 0, emptyList()),
    val cities: List<City> = emptyList(),
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val repository: SessionRepository,
    private val manager: ParkingSessionManager,
    streets: StreetRepository,
    clock: Clock,
) : ViewModel() {

    private val filter = MutableStateFlow(HistoryFilter())

    val state = combine(repository.all, filter) { all, current ->
        val now = clock.instant()
        val zone = ZoneId.systemDefault()
        HistoryState(
            filter = current,
            sessions = HistoryQuery.apply(all, current, now, zone),
            spend = HistoryQuery.spend(all, now, zone),
            cities = streets.cities(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryState())

    fun change(transform: (HistoryFilter) -> HistoryFilter) = filter.update(transform)

    fun delete(id: Long) {
        viewModelScope.launch { repository.delete(id) }
    }

    fun setCost(id: Long, cents: Long) {
        viewModelScope.launch { manager.setCost(id, cents) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen(
    onParkAgain: (Long) -> Unit,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<ParkingSession?>(null) }
    val filter = state.filter

    Column(Modifier.fillMaxSize()) {
        ScreenBar("Parking history")
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Section("Street parking spend") {
                    Text(Money.format(state.spend.totalCents), style = MaterialTheme.typography.headlineMedium)
                    Text("This month: ${Money.format(state.spend.thisMonthCents)}")
                    if (state.spend.cumulative.size > 1) SpendChart(state.spend.cumulative)
                }
            }
            item {
                OutlinedTextField(
                    value = filter.query,
                    onValueChange = { text -> viewModel.change { it.copy(query = text) } },
                    label = { Text("Search address or zone ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = filter.cityId == null,
                        onClick = { viewModel.change { it.copy(cityId = null) } },
                        label = { Text("All cities") },
                    )
                    state.cities.forEach { city ->
                        FilterChip(
                            selected = filter.cityId == city.id,
                            onClick = { viewModel.change { it.copy(cityId = city.id) } },
                            label = { Text(city.name) },
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HistoryRange.entries.forEach { range ->
                        FilterChip(
                            selected = filter.range == range,
                            onClick = { viewModel.change { it.copy(range = range) } },
                            label = { Text(range.label) },
                        )
                    }
                }
                Text("Sort by", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HistorySort.entries.forEach { sort ->
                        FilterChip(
                            selected = filter.sort == sort,
                            onClick = { viewModel.change { it.copy(sort = sort) } },
                            label = { Text(sort.label) },
                        )
                    }
                }
            }
            if (state.sessions.isEmpty()) item { Text("No past sessions match.") }
            items(state.sessions, key = { it.id }) { session ->
                ListItem(
                    modifier = Modifier.clickable { selected = session },
                    headlineContent = { Text(session.address) },
                    supportingContent = {
                        Text(formatDateTime(session.startedAt, ZoneId.of(session.timeZoneId)))
                    },
                    trailingContent = { Text(Money.format(session.costCents)) },
                )
            }
        }
    }

    selected?.let { session ->
        SessionDialog(
            session = session,
            onDismiss = { selected = null },
            onParkAgain = {
                selected = null
                onParkAgain(session.id)
            },
            onSaveCost = {
                viewModel.setCost(session.id, it)
                selected = null
            },
            onDelete = {
                viewModel.delete(session.id)
                selected = null
            },
        )
    }
}

@Composable
private fun SessionDialog(
    session: ParkingSession,
    onDismiss: () -> Unit,
    onParkAgain: () -> Unit,
    onSaveCost: (Long) -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var cost by rememberSaveable(session.id) { mutableStateOf(Money.plain(session.costCents)) }
    val cents = Money.parseCents(cost)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(session.address) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                session.side?.let { Text(it.label) }
                OutlinedTextField(
                    value = cost,
                    onValueChange = { cost = it },
                    label = { Text("Cost in dollars") },
                    isError = cents == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
                OutlinedButton(onClick = { cents?.let(onSaveCost) }, enabled = cents != null) {
                    Text("Save cost")
                }
                OutlinedButton(onClick = { openInMaps(context, session.location, session.address) }) {
                    Text("Open in Maps")
                }
                TextButton(onClick = onDelete) { Text("Delete from history") }
            }
        },
        confirmButton = { TextButton(onClick = onParkAgain) { Text("Park here again") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** Cumulative spend as a step line, spaced by time. */
@Composable
private fun SpendChart(points: List<SpendPoint>) {
    val color = MaterialTheme.colorScheme.primary
    val axis = MaterialTheme.colorScheme.outlineVariant
    val total = points.last().totalCents
    Canvas(
        Modifier.fillMaxWidth().height(96.dp).padding(top = 8.dp)
            .semantics { contentDescription = "Cumulative spend rising to ${Money.format(total)}" },
    ) {
        val first = points.first().at.epochSecond
        val span = (points.last().at.epochSecond - first).coerceAtLeast(1)
        fun position(index: Int): Offset {
            val point = points[index]
            val x = (point.at.epochSecond - first).toFloat() / span * size.width
            val y = size.height - point.totalCents.toFloat() / total.coerceAtLeast(1) * size.height
            return Offset(x, y)
        }
        drawLine(axis, Offset(0f, size.height), Offset(size.width, size.height), 2f)
        for (i in 1 until points.size) {
            val from = position(i - 1)
            val to = position(i)
            val corner = Offset(to.x, from.y)
            drawLine(color, from, corner, 5f)
            drawLine(color, corner, to, 5f)
        }
    }
}

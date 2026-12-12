package com.curbspot.app.ui.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.StreetReport
import com.curbspot.app.domain.repository.StreetRepository
import com.curbspot.app.ui.components.DemoDataNotice
import com.curbspot.app.ui.components.Loading
import com.curbspot.app.ui.components.ScreenBar
import com.curbspot.app.ui.components.Section
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class AreaStatsViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val streets: StreetRepository,
) : ViewModel() {

    private val _reports = MutableStateFlow<List<StreetReport>?>(null)
    val reports = _reports.asStateFlow()

    init {
        val cityId = savedState.get<String>("cityId").orEmpty()
        val lat = savedState.get<String>("lat")?.toDoubleOrNull()
        val lng = savedState.get<String>("lng")?.toDoubleOrNull()
        val street = savedState.get<String>("street")
        viewModelScope.launch {
            val point = if (lat != null && lng != null) GeoPoint(lat, lng) else streets.city(cityId).center
            _reports.value = if (street != null) {
                streets.search(cityId, point, street)
            } else {
                streets.nearby(cityId, point)
            }
        }
    }
}

private data class Line(val segmentId: String, val text: String)

@Composable
fun AreaStatsScreen(
    onBack: () -> Unit,
    onOpenSpot: (String) -> Unit,
    viewModel: AreaStatsViewModel = hiltViewModel(),
) {
    val reports by viewModel.reports.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Area statistics", onBack)
        val list = reports
        if (list == null) {
            Loading()
            return@Column
        }
        DemoDataNotice()

        fun line(report: StreetReport, text: String) =
            Line(report.segment.id, "${report.segment.displayName}: $text")

        fun occupancyShare(report: StreetReport): Double {
            val spaces = report.estimate.sides.sumOf { it.spaces }
            return if (spaces == 0) 1.0 else 1.0 - report.estimate.totalSpots.toDouble() / spaces
        }

        val sections = listOf(
            "Most congested" to list.sortedByDescending(::occupancyShare).take(3)
                .map { line(it, "${(occupancyShare(it) * 100).toInt()}% unavailable") },
            "Best availability" to list.sortedByDescending { it.estimate.totalSpots }.take(3)
                .map { line(it, "${it.estimate.totalSpots} spots") },
            "Construction and blockages" to list.flatMap { r ->
                r.segment.construction.map { line(r, it.description) }
            },
            "No-standing and no-parking zones" to list.flatMap { r ->
                r.segment.restrictions.map { line(r, "${it.side.label}, ${it.description}") }
            },
            "Speed limits" to list.map { line(it, "${it.segment.speedLimitMph} mph") },
            "Speed bumps" to list.map { line(it, "${it.segment.speedBumps}") },
            "Parking in front of schools" to list.flatMap { r ->
                r.segment.schoolParking.map {
                    line(r, "${it.side.label}, ${if (it.permitted) "permitted" else "not permitted"}")
                }
            },
            "Signage" to list.flatMap { r -> r.segment.signs.map { line(r, "${it.side.label}, ${it.text}") } },
            "Public parking zone IDs" to list.mapNotNull { r ->
                r.segment.publicParking?.let { line(r, it.zoneId) }
            },
        )

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            sections.forEach { (title, lines) ->
                item {
                    Section(title) {
                        if (lines.isEmpty()) Text("None on file")
                        lines.forEach {
                            Text(
                                it.text,
                                Modifier.fillMaxWidth()
                                    .clickable { onOpenSpot(it.segmentId) }
                                    .padding(vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

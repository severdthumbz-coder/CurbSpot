package com.curbspot.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.curbspot.app.domain.logic.CurbSchedule
import com.curbspot.app.domain.logic.Geo
import com.curbspot.app.domain.logic.LocationSampling
import com.curbspot.app.domain.logic.bestFix
import com.curbspot.app.domain.model.City
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.StreetReport
import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.model.ThemeMode
import com.curbspot.app.domain.repository.GeocodingRepository
import com.curbspot.app.domain.repository.LocationRepository
import com.curbspot.app.domain.repository.SettingsRepository
import com.curbspot.app.domain.repository.StreetRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DestinationResult(
    val label: String,
    val report: StreetReport,
    val recommendedSide: StreetSide?,
)

data class SearchState(
    val cities: List<City>,
    val city: City,
    val query: String = "",
    val userLocation: GeoPoint? = null,
    val cameraTarget: GeoPoint,
    val reports: List<StreetReport> = emptyList(),
    val destination: DestinationResult? = null,
    val loading: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val streets: StreetRepository,
    private val geocoding: GeocodingRepository,
    private val location: LocationRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
) : ViewModel() {

    private val _state = MutableStateFlow(
        streets.cities().first().let { SearchState(streets.cities(), it, cameraTarget = it.center) },
    )
    val state = _state.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            var first = true
            settings.settings.map { it.cityId }.distinctUntilChanged().collect { id ->
                val city = streets.city(id)
                searchJob?.cancel()
                _state.update {
                    it.copy(
                        city = city,
                        destination = null,
                        message = null,
                        loading = false,
                        cameraTarget = city.center,
                    )
                }
                refresh()
                // Don't yank the map back to the user after they pick a different city.
                locate(evenOutsideCity = first)
                first = false
            }
        }
    }

    fun onQueryChange(value: String) = _state.update { it.copy(query = value) }

    fun selectCity(id: String) {
        viewModelScope.launch { settings.setCity(id) }
    }

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }

    /** Centres on the user unless a destination has already been searched. */
    fun locate(evenOutsideCity: Boolean = true) {
        viewModelScope.launch {
            val fix = location.current() ?: return@launch
            _state.update {
                val move = it.destination == null &&
                    (evenOutsideCity || Geo.distanceMeters(fix.point, it.city.center) < CITY_RADIUS_METERS)
                it.copy(userLocation = fix.point, cameraTarget = if (move) fix.point else it.cameraTarget)
            }
            refresh()
        }
    }

    fun showCity() = _state.update { it.copy(cameraTarget = it.city.center, destination = null) }

    fun search() {
        val query = _state.value.query.trim()
        if (query.isEmpty()) return
        val city = _state.value.city
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, message = null) }
            val place = geocoding.find(query, city)
            val reports: List<StreetReport>
            val label: String
            if (place != null) {
                reports = streets.search(
                    city.id, place.location, place.streetName ?: "Nearby street", place.streetBearing,
                )
                label = place.label
            } else {
                val match = streets.findStreet(city.id, query)
                reports = listOfNotNull(match)
                label = match?.segment?.streetName.orEmpty()
            }
            val first = reports.firstOrNull()
            if (first == null) {
                _state.update {
                    it.copy(loading = false, message = "Couldn't find that address in ${city.name}.")
                }
                return@launch
            }
            _state.update {
                it.copy(
                    loading = false,
                    reports = reports,
                    destination = DestinationResult(label, first, recommend(first, city)),
                    cameraTarget = first.segment.location,
                )
            }
            sampleUserLocation()
        }
    }

    /** Sharpens the "you are here" pin, and warms up GPS before the driver arrives. */
    private suspend fun sampleUserLocation() {
        if (!location.hasPermission()) return
        location.bestFix(LocationSampling.SEARCH_WINDOW_MILLIS) { fix ->
            _state.update { it.copy(userLocation = fix.point) }
        }
    }

    /** Re-estimates what is on screen; called periodically so marker colours stay current. */
    fun refresh() {
        viewModelScope.launch {
            val before = _state.value
            val destination = before.destination
            if (destination != null) {
                val updated = before.reports.mapNotNull { streets.report(it.segment.id) }
                val first = updated.firstOrNull { it.segment.id == destination.report.segment.id }
                    ?: return@launch
                _state.update {
                    if (it.destination != destination) return@update it
                    it.copy(
                        reports = updated,
                        destination = destination.copy(
                            report = first,
                            recommendedSide = recommend(first, it.city),
                        ),
                    )
                }
            } else {
                val user = before.userLocation
                    ?.takeIf { Geo.distanceMeters(it, before.city.center) < CITY_RADIUS_METERS }
                val reports = streets.nearby(before.city.id, user ?: before.city.center)
                _state.update {
                    if (it.destination != null || it.city != before.city) it else it.copy(reports = reports)
                }
            }
        }
    }

    private suspend fun recommend(report: StreetReport, city: City): StreetSide? =
        CurbSchedule.recommendedSide(
            sides = report.estimate.usableSides,
            rules = report.segment.alternateSide,
            at = clock.instant(),
            zone = ZoneId.of(city.timeZoneId),
            suspended = streets.suspendedDates(city.id),
        )

    private companion object {
        const val CITY_RADIUS_METERS = 60_000.0
    }
}

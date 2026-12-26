package com.curbspot.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.curbspot.app.domain.logic.Cities
import com.curbspot.app.domain.logic.CurbSchedule
import com.curbspot.app.domain.logic.Geo
import com.curbspot.app.domain.logic.LocationSampling
import com.curbspot.app.domain.logic.bestFix
import com.curbspot.app.domain.model.City
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.LiveParking
import com.curbspot.app.domain.repository.LiveParkingRepository
import com.curbspot.app.domain.model.StreetReport
import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.model.ThemeMode
import com.curbspot.app.domain.repository.GeocodingRepository
import com.curbspot.app.domain.repository.LocationRepository
import com.curbspot.app.domain.repository.SettingsRepository
import com.curbspot.app.domain.repository.StreetRepository
import com.curbspot.app.domain.HeadingTracker
import com.curbspot.app.domain.SearchRequests
import com.curbspot.app.domain.model.Destination
import com.curbspot.app.domain.model.SavedPlace
import com.curbspot.app.domain.model.SearchTarget
import com.curbspot.app.domain.model.Trip
import com.curbspot.app.domain.repository.SavedPlacesRepository
import com.curbspot.app.domain.repository.TrafficDirectionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DestinationResult(
    val label: String,
    val report: StreetReport,
    val recommendedSide: StreetSide?,
    /** The address itself, or null when the search matched only a street name. */
    val point: GeoPoint? = null,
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
    val places: List<SavedPlace> = emptyList(),
    val trip: Trip? = null,
    /** The map keeps the driver in view until they move it themselves. */
    val following: Boolean = false,
    /** Observed availability near the destination, or near what is being browsed. */
    val live: LiveParking? = null,
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val streets: StreetRepository,
    private val geocoding: GeocodingRepository,
    private val location: LocationRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
    private val traffic: TrafficDirectionRepository,
    private val savedPlaces: SavedPlacesRepository,
    private val requests: SearchRequests,
    private val tracker: HeadingTracker,
    private val liveParking: LiveParkingRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(
        streets.cities().first().let { SearchState(streets.cities(), it, cameraTarget = it.center) },
    )
    val state = _state.asStateFlow()

    private var searchJob: Job? = null
    private var liveJob: Job? = null

    /** A saved address waiting for its city to be selected. */
    private var queued: SearchTarget? = null

    init {
        viewModelScope.launch {
            var first = true
            settings.settings.map { it.cityId }.distinctUntilChanged().collect { id ->
                val city = streets.city(id)
                searchJob?.cancel()
                liveJob?.cancel()
                _state.update {
                    it.copy(
                        city = city,
                        destination = null,
                        message = null,
                        loading = false,
                        cameraTarget = city.center,
                        live = null,
                    )
                }
                refresh()
                val target = queued?.takeIf { waiting -> waiting.cityId == id }
                if (target != null) {
                    queued = null
                    show(target)
                } else {
                    // Don't yank the map back to the user after they pick a different city.
                    locate(evenOutsideCity = first)
                }
                first = false
            }
        }
        viewModelScope.launch {
            savedPlaces.places.collect { places -> _state.update { it.copy(places = places) } }
        }
        viewModelScope.launch {
            requests.pending.filterNotNull().collect { target ->
                requests.pending.value = null
                show(target)
            }
        }
        viewModelScope.launch {
            tracker.trip.collect { trip ->
                _state.update {
                    it.copy(
                        trip = trip,
                        userLocation = trip?.position ?: it.userLocation,
                        following = trip != null && (it.following || it.trip == null),
                    )
                }
            }
        }
    }

    /** Shows parking around a saved address, changing city first if it is in another one. */
    fun show(target: SearchTarget) {
        if (target.cityId != _state.value.city.id) {
            queued = target
            selectCity(target.cityId)
            return
        }
        val city = _state.value.city
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, message = null, query = target.label) }
            val street = geocoding.streetAt(target.location, city)
            showAround(city, target.location, target.label, street?.streetName, street?.streetBearing)
        }
    }

    /** Sets off for the searched destination. The screen starts the service that follows the drive. */
    fun headThere(): Boolean {
        val current = _state.value
        val destination = current.destination ?: return false
        val others = current.reports.map { it.segment.id }.filterNot { it == destination.report.segment.id }
        tracker.start(
            Destination(
                cityId = current.city.id,
                label = destination.label,
                location = destination.point ?: destination.report.segment.location,
                segmentIds = listOf(destination.report.segment.id) + others,
            ),
        )
        _state.update { it.copy(trip = tracker.trip.value, following = true) }
        return true
    }

    fun stopHeading() = tracker.stop()

    fun setFollowing(following: Boolean) = _state.update { it.copy(following = following && it.trip != null) }

    /** Parking is on the street, so the blocks are placed there and the pin stays on the building. */
    private suspend fun showAround(
        city: City,
        point: GeoPoint,
        label: String,
        streetName: String?,
        streetBearing: Double?,
    ) {
        val curb = traffic.curbPoint(point, streetBearing) ?: point
        val reports = streets.search(city.id, curb, streetName ?: "Nearby street", streetBearing)
        showReports(city, reports, label, point)
    }

    private suspend fun showReports(city: City, reports: List<StreetReport>, label: String, point: GeoPoint?) {
        val first = reports.firstOrNull()
        if (first == null) {
            _state.update { it.copy(loading = false, message = "Couldn't find that address in ${city.name}.") }
            return
        }
        val side = recommend(first, city)
        _state.update {
            it.copy(
                loading = false,
                reports = reports,
                destination = DestinationResult(label, first, side, point),
                cameraTarget = point ?: first.segment.location,
                following = false,
                live = null,
            )
        }
        loadLive(city, point ?: first.segment.location)
        sampleUserLocation()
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
            // Standing in another listed city: switch to it, and the city change re-centres the map here.
            // Only when asked to go there: a city the user just picked by hand must stay picked.
            val here = Cities.nearest(fix.point)
            if (evenOutsideCity && here != null && here.id != _state.value.city.id && _state.value.destination == null) {
                _state.update { it.copy(userLocation = fix.point) }
                selectCity(here.id)
                return@launch
            }
            _state.update {
                val move = it.destination == null &&
                    (evenOutsideCity || Geo.distanceMeters(fix.point, it.city.center) < CITY_RADIUS_METERS)
                it.copy(userLocation = fix.point, cameraTarget = if (move) fix.point else it.cameraTarget)
            }
            refresh()
        }
    }

    fun showCity() {
        liveJob?.cancel()
        _state.update { it.copy(cameraTarget = it.city.center, destination = null, live = null) }
        refresh()
    }

    /** Loaded on its own, so a slow city feed never holds up the rest of the screen. */
    private fun loadLive(city: City, point: GeoPoint) {
        liveJob?.cancel()
        liveJob = viewModelScope.launch {
            val result = liveParking.around(city.id, point)
            _state.update { if (it.city != city) it else it.copy(live = result) }
        }
    }

    fun search() {
        val query = _state.value.query.trim()
        if (query.isEmpty()) return
        val city = _state.value.city
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, message = null) }
            val place = geocoding.find(query, city)
            if (place != null) {
                showAround(city, place.location, place.label, place.streetName, place.streetBearing)
            } else {
                val match = streets.findStreet(city.id, query)
                showReports(city, listOfNotNull(match), match?.segment?.streetName.orEmpty(), null)
            }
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
                loadLive(before.city, destination.point ?: destination.report.segment.location)
            } else {
                val user = before.userLocation
                    ?.takeIf { Geo.distanceMeters(it, before.city.center) < CITY_RADIUS_METERS }
                val center = user ?: before.city.center
                val reports = streets.nearby(before.city.id, center)
                _state.update {
                    if (it.destination != null || it.city != before.city) it else it.copy(reports = reports)
                }
                if (_state.value.destination == null && _state.value.city == before.city) {
                    loadLive(before.city, center)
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

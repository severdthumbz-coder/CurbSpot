package com.curbspot.app.ui.favorites

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.curbspot.app.domain.SearchRequests
import com.curbspot.app.domain.model.Favorite
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.PlaceKind
import com.curbspot.app.domain.model.SavedPlace
import com.curbspot.app.domain.model.SearchTarget
import com.curbspot.app.domain.repository.FavoritesRepository
import com.curbspot.app.domain.repository.GeocodingRepository
import com.curbspot.app.domain.repository.LocationRepository
import com.curbspot.app.domain.repository.SavedPlacesRepository
import com.curbspot.app.domain.repository.SettingsRepository
import com.curbspot.app.domain.repository.StreetRepository
import com.curbspot.app.ui.components.ScreenBar
import com.curbspot.app.ui.components.Section
import com.curbspot.app.ui.components.openInMaps
import com.curbspot.app.ui.permissions.NearbyAlertPermissionCard
import com.curbspot.app.ui.permissions.NotificationPermissionCard
import com.curbspot.app.ui.permissions.rememberLocationRequest
import com.curbspot.app.ui.permissions.rememberPermissionStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class FavoritesViewModel @Inject constructor(
    private val repository: FavoritesRepository,
    private val location: LocationRepository,
    private val geocoding: GeocodingRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
    private val streets: StreetRepository,
    private val savedPlaces: SavedPlacesRepository,
    private val requests: SearchRequests,
) : ViewModel() {

    val favorites = repository.favorites
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    fun remove(id: Long) {
        viewModelScope.launch { repository.remove(id) }
    }

    val places = savedPlaces.places
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _addressMessage = MutableStateFlow<String?>(null)
    val addressMessage = _addressMessage.asStateFlow()

    fun removePlace(kind: PlaceKind) {
        viewModelScope.launch { savedPlaces.clear(kind) }
    }

    /** Asks the Search screen to show parking around a saved address. */
    fun findParking(cityId: String, label: String, location: GeoPoint) {
        requests.pending.value = SearchTarget(cityId, label, location)
    }

    /** Looks up a typed address in the selected city and saves it as Home, Work or a favorite. */
    fun addAddress(name: String, address: String, kind: PlaceKind?) {
        val query = address.trim()
        if (query.isEmpty()) {
            _addressMessage.value = "Type an address first."
            return
        }
        viewModelScope.launch {
            _addressMessage.value = "Looking up the address..."
            val city = streets.city(settings.current().cityId)
            val place = geocoding.find(query, city)
            if (place == null) {
                _addressMessage.value = "Couldn't find that address in ${city.name}."
                return@launch
            }
            if (kind != null) {
                savedPlaces.save(SavedPlace(kind, city.id, place.label, place.location))
                _addressMessage.value = "Saved ${kind.label}: ${place.label}"
            } else {
                repository.add(
                    Favorite(
                        segmentId = null,
                        cityId = city.id,
                        label = name.trim().ifEmpty { place.label },
                        location = place.location,
                        createdAt = clock.instant(),
                    ),
                )
                _addressMessage.value = "Saved ${place.label}"
            }
        }
    }

    fun addCurrentLocation(name: String) {
        viewModelScope.launch {
            _message.value = "Getting your location..."
            val point = location.current()?.point
            if (point == null) {
                _message.value = "Couldn't get your location."
                return@launch
            }
            val label = name.trim().ifEmpty { geocoding.describe(point) ?: "Saved location" }
            repository.add(
                Favorite(
                    segmentId = null,
                    cityId = settings.current().cityId,
                    label = label,
                    location = point,
                    createdAt = clock.instant(),
                ),
            )
            _message.value = "Saved $label"
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FavoritesScreen(
    onOpenSpot: (String, String) -> Unit,
    onFindParking: () -> Unit,
    viewModel: FavoritesViewModel = hiltViewModel(),
) {
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val (permissions, refresh) = rememberPermissionStatus()
    var name by rememberSaveable { mutableStateOf("") }
    val places by viewModel.places.collectAsStateWithLifecycle()
    val addressMessage by viewModel.addressMessage.collectAsStateWithLifecycle()
    var address by rememberSaveable { mutableStateOf("") }
    var addressName by rememberSaveable { mutableStateOf("") }
    val findParking = { cityId: String, label: String, location: GeoPoint ->
        viewModel.findParking(cityId, label, location)
        onFindParking()
    }
    val requestLocation = rememberLocationRequest { granted ->
        refresh()
        if (granted) viewModel.addCurrentLocation(name)
    }

    Column(Modifier.fillMaxSize()) {
        ScreenBar("Favorites")
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { NearbyAlertPermissionCard(permissions, refresh) }
            item { NotificationPermissionCard(permissions, refresh) }
            item {
                Section("Save an address") {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text("Address, store or landmark") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = addressName,
                        onValueChange = { addressName = it },
                        label = { Text("Name for a favorite (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { viewModel.addAddress(addressName, address, PlaceKind.HOME) }) {
                            Text("Set Home")
                        }
                        Button(onClick = { viewModel.addAddress(addressName, address, PlaceKind.WORK) }) {
                            Text("Set Work")
                        }
                        OutlinedButton(onClick = { viewModel.addAddress(addressName, address, null) }) {
                            Text("Add favorite")
                        }
                    }
                    addressMessage?.let { Text(it) }
                }
            }
            items(places, key = { it.kind.name }) { place ->
                ListItem(
                    modifier = Modifier.clickable { findParking(place.cityId, place.label, place.location) },
                    leadingContent = {
                        Icon(
                            if (place.kind == PlaceKind.HOME) Icons.Default.Home else Icons.Default.Work,
                            contentDescription = null,
                        )
                    },
                    headlineContent = { Text(place.kind.label) },
                    supportingContent = { Text(place.label) },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { openInMaps(context, place.location, place.label) }) {
                                Icon(Icons.Default.Navigation, contentDescription = "Open in Maps")
                            }
                            IconButton(onClick = { viewModel.removePlace(place.kind) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove ${place.kind.label}")
                            }
                        }
                    },
                )
            }
            item {
                Section("Save where you are") {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Name (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(onClick = {
                        if (permissions.location) viewModel.addCurrentLocation(name) else requestLocation()
                    }) { Text("Add to favorites") }
                    message?.let { Text(it) }
                }
            }
            if (favorites.isEmpty()) item { Text("No favorites yet. Tap the heart on a spot to add one.") }
            items(favorites, key = { it.id }) { favorite ->
                val segmentId = favorite.segmentId
                ListItem(
                    modifier = Modifier.clickable {
                        if (segmentId != null) {
                            onOpenSpot(segmentId, favorite.label)
                        } else {
                            findParking(favorite.cityId, favorite.label, favorite.location)
                        }
                    },
                    headlineContent = { Text(favorite.label) },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { openInMaps(context, favorite.location, favorite.label) }) {
                                Icon(Icons.Default.Navigation, contentDescription = "Open in Maps")
                            }
                            IconButton(onClick = { viewModel.remove(favorite.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove favorite")
                            }
                        }
                    },
                )
            }
        }
    }
}

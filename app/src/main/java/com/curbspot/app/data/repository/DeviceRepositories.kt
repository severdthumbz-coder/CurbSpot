package com.curbspot.app.data.repository

import com.curbspot.app.domain.model.VehicleType
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.os.Build
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.curbspot.app.domain.logic.Geo
import com.curbspot.app.domain.logic.PlaceLabel
import com.curbspot.app.domain.logic.StreetDirections
import com.curbspot.app.domain.model.AppSettings
import com.curbspot.app.domain.model.City
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.LocationFix
import com.curbspot.app.domain.model.Place
import com.curbspot.app.domain.model.ThemeMode
import com.curbspot.app.domain.repository.GeocodingRepository
import com.curbspot.app.domain.repository.LocationRepository
import com.curbspot.app.domain.repository.SettingsRepository
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val Context.settingsStore by preferencesDataStore("settings")

@Singleton
class DataStoreSettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) : SettingsRepository {

    private object Keys {
        val theme = stringPreferencesKey("theme")
        val city = stringPreferencesKey("city")
        val cleaningLead = intPreferencesKey("cleaning_lead")
        val expiryLead = intPreferencesKey("expiry_lead")
        val nearby = booleanPreferencesKey("nearby_alerts")
        val carAddress = stringPreferencesKey("car_bt_address")
        val carName = stringPreferencesKey("car_bt_name")
        val vehicleType = stringPreferencesKey("vehicle_type")
        val tourSeen = booleanPreferencesKey("tour_seen")
    }

    override val settings: Flow<AppSettings> = context.settingsStore.data
        .catch { if (it is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw it }
        .map(::read)

    private fun read(p: Preferences): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            themeMode = ThemeMode.entries.firstOrNull { it.name == p[Keys.theme] } ?: defaults.themeMode,
            cityId = p[Keys.city] ?: defaults.cityId,
            cleaningLeadMinutes = p[Keys.cleaningLead] ?: defaults.cleaningLeadMinutes,
            expiryLeadMinutes = p[Keys.expiryLead] ?: defaults.expiryLeadMinutes,
            nearbyAlertsEnabled = p[Keys.nearby] ?: defaults.nearbyAlertsEnabled,
            carDeviceAddress = p[Keys.carAddress],
            carDeviceName = p[Keys.carName],
            vehicleType = VehicleType.entries.firstOrNull { it.name == p[Keys.vehicleType] },
            tourSeen = p[Keys.tourSeen] ?: defaults.tourSeen,
        )
    }

    override suspend fun current(): AppSettings = settings.first()

    private suspend fun write(change: (MutablePreferences) -> Unit) {
        context.settingsStore.edit { change(it) }
    }

    override suspend fun setTourSeen(seen: Boolean) = write { it[Keys.tourSeen] = seen }

    override suspend fun setThemeMode(mode: ThemeMode) = write { it[Keys.theme] = mode.name }

    override suspend fun setCity(cityId: String) = write { it[Keys.city] = cityId }

    override suspend fun setLeadTimes(cleaningMinutes: Int, expiryMinutes: Int) = write {
        it[Keys.cleaningLead] = cleaningMinutes
        it[Keys.expiryLead] = expiryMinutes
    }

    override suspend fun setNearbyAlerts(enabled: Boolean) = write { it[Keys.nearby] = enabled }

    override suspend fun setVehicleType(type: VehicleType?) = write {
        if (type == null) it.remove(Keys.vehicleType) else it[Keys.vehicleType] = type.name
    }

    override suspend fun setCarDevice(address: String?, name: String?) = write {
        if (address == null) {
            it.remove(Keys.carAddress)
            it.remove(Keys.carName)
        } else {
            it[Keys.carAddress] = address
            it[Keys.carName] = name ?: address
        }
    }
}

/** Real geocoding through the platform Geocoder. Needs a network and a device geocoder service. */
class AndroidGeocodingRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) : GeocodingRepository {

    override suspend fun find(query: String, city: City): Place? {
        // First "name, city"; some landmarks only resolve from the bare name inside a bounding box.
        val address = inCity(byName("$query, ${city.name}"), city)
            ?: inCity(byNameNear(query, city.center), city)
            ?: return null
        val point = GeoPoint(address.latitude, address.longitude)
        val line = address.getAddressLine(0)
        // A query that starts with a house number is an address; "Starbucks" or "Central Park" is a name.
        val isStreetAddress = query.trim().firstOrNull()?.isDigit() == true
        // Parks, airports and museums often have no street, so ask what is at those coordinates.
        val street = address.takeIf { it.thoroughfare != null && it.subThoroughfare != null }
            ?: at(point).firstOrNull { it.thoroughfare != null }
        val streetName = address.thoroughfare ?: street?.thoroughfare
        return Place(
            label = PlaceLabel.make(query, line, isStreetAddress),
            location = point,
            streetName = streetName,
            streetBearing = street?.takeIf { it.thoroughfare == streetName }?.let { bearingOf(it) }
                ?: streetName?.takeIf { city.id == "nyc" && isManhattan(address) }
                    ?.let(StreetDirections::manhattanBearing),
        )
    }

    override suspend fun streetAt(point: GeoPoint, city: City): Place? {
        val results = at(point)
        val house = results.firstOrNull { it.thoroughfare != null && it.subThoroughfare != null }
            ?: results.firstOrNull { it.thoroughfare != null }
            ?: return null
        val name = house.thoroughfare ?: return null
        return Place(
            label = name,
            location = point,
            streetName = name,
            streetBearing = bearingOf(house)
                ?: name.takeIf { city.id == "nyc" && isManhattan(house) }
                    ?.let(StreetDirections::manhattanBearing),
        )
    }

    /**
     * Which way the street runs, found by looking up another house number on it. Returns null
     * if the device's geocoder cannot place a second house.
     */
    private suspend fun bearingOf(house: Address): Double? {
        val name = house.thoroughfare ?: return null
        val number = house.subThoroughfare?.toIntOrNull() ?: return null
        if (!house.hasLatitude() || !house.hasLongitude()) return null
        val start = GeoPoint(house.latitude, house.longitude)
        val area = listOfNotNull(house.subLocality ?: house.locality, house.adminArea, house.postalCode)
            .joinToString(", ")
        return withTimeoutOrNull(BEARING_TIMEOUT_MILLIS) {
            // Even steps stay on the same side of the street.
            for (step in listOf(40, -40, 100, -100)) {
                if (number + step <= 0) continue
                val other = byName("${number + step} $name, $area").firstOrNull {
                    it.thoroughfare == name && it.subThoroughfare != null &&
                        it.hasLatitude() && it.hasLongitude()
                } ?: continue
                val end = GeoPoint(other.latitude, other.longitude)
                if (Geo.distanceMeters(start, end) in 25.0..600.0) {
                    return@withTimeoutOrNull StreetDirections.bearing(start, end)
                }
            }
            null
        }
    }

    private fun isManhattan(address: Address): Boolean =
        address.subLocality == "Manhattan" || address.getAddressLine(0)?.contains(", New York, NY") == true

    /** Rejects same-named places in other towns. */
    private fun inCity(results: List<Address>, city: City): Address? = results.firstOrNull {
        it.hasLatitude() && it.hasLongitude() &&
            Geo.distanceMeters(city.center, GeoPoint(it.latitude, it.longitude)) < CITY_RADIUS_METERS
    }

    @Suppress("DEPRECATION")
    private suspend fun byName(text: String): List<Address> = lookup { geocoder ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            geocoder.await { listener -> getFromLocationName(text, 5, listener) }
        } else {
            geocoder.getFromLocationName(text, 5).orEmpty()
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun byNameNear(text: String, center: GeoPoint): List<Address> = lookup { geocoder ->
        val south = center.lat - SEARCH_BOX_DEGREES
        val west = center.lng - SEARCH_BOX_DEGREES
        val north = center.lat + SEARCH_BOX_DEGREES
        val east = center.lng + SEARCH_BOX_DEGREES
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            geocoder.await { listener -> getFromLocationName(text, 5, south, west, north, east, listener) }
        } else {
            geocoder.getFromLocationName(text, 5, south, west, north, east).orEmpty()
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun at(point: GeoPoint): List<Address> = lookup { geocoder ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            geocoder.await { listener -> getFromLocation(point.lat, point.lng, 3, listener) }
        } else {
            geocoder.getFromLocation(point.lat, point.lng, 3).orEmpty()
        }
    }

    @Suppress("DEPRECATION")
    override suspend fun describe(point: GeoPoint): String? = lookup { geocoder ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            geocoder.await { listener -> getFromLocation(point.lat, point.lng, 1, listener) }
        } else {
            geocoder.getFromLocation(point.lat, point.lng, 1).orEmpty()
        }
    }.firstOrNull()?.getAddressLine(0)

    private suspend fun lookup(query: suspend (Geocoder) -> List<Address>): List<Address> {
        if (!Geocoder.isPresent()) return emptyList()
        return withContext(Dispatchers.IO) {
            try {
                withTimeoutOrNull(TIMEOUT_MILLIS) { query(Geocoder(context)) }.orEmpty()
            } catch (e: IOException) {
                emptyList<Address>()
            }
        }
    }

    /** The listener type only exists on API 33+, so it must not be touched on older devices. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun Geocoder.await(
        request: Geocoder.(Geocoder.GeocodeListener) -> Unit,
    ): List<Address> = suspendCancellableCoroutine { continuation ->
        request(
            object : Geocoder.GeocodeListener {
                override fun onGeocode(addresses: MutableList<Address>) {
                    if (continuation.isActive) continuation.resume(addresses)
                }

                override fun onError(errorMessage: String?) {
                    if (continuation.isActive) continuation.resume(emptyList<Address>())
                }
            },
        )
    }

    private companion object {
        const val CITY_RADIUS_METERS = 60_000.0
        const val SEARCH_BOX_DEGREES = 0.35
        const val BEARING_TIMEOUT_MILLIS = 6_000L
        const val TIMEOUT_MILLIS = 8_000L
    }
}

class FusedLocationRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) : LocationRepository {

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    override fun hasPermission(): Boolean =
        granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)

    @SuppressLint("MissingPermission")
    override suspend fun current(): LocationFix? {
        if (!hasPermission()) return null
        val client = LocationServices.getFusedLocationProviderClient(context)
        val cancel = CancellationTokenSource()
        return try {
            val location = withTimeoutOrNull(TIMEOUT_MILLIS) {
                client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancel.token).await()
            }
            location?.toFix()
        } catch (e: SecurityException) {
            null
        } finally {
            cancel.cancel()
        }
    }

    @SuppressLint("MissingPermission")
    override fun updates(): Flow<LocationFix> = callbackFlow {
        if (!hasPermission()) {
            close()
            return@callbackFlow
        }
        val client = LocationServices.getFusedLocationProviderClient(context)
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.forEach { trySend(it.toFix()) }
            }
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, UPDATE_MILLIS)
            .setMinUpdateIntervalMillis(UPDATE_MILLIS / 2)
            // A cached position may be from before the car stopped.
            .setMaxUpdateAgeMillis(0)
            .build()
        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (e: SecurityException) {
            close()
        }
        awaitClose { client.removeLocationUpdates(callback) }
    }

    private fun Location.toFix() =
        LocationFix(GeoPoint(latitude, longitude), if (hasAccuracy()) accuracy else null)

    private companion object {
        const val TIMEOUT_MILLIS = 15_000L
        const val UPDATE_MILLIS = 1_000L
    }
}

package com.curbspot.app.domain.repository

import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.model.ParkedPlace
import com.curbspot.app.domain.logic.MoveReason
import com.curbspot.app.domain.model.OneWayStreet
import com.curbspot.app.domain.model.VehicleType
import com.curbspot.app.domain.model.AppSettings
import com.curbspot.app.domain.model.City
import com.curbspot.app.domain.model.Favorite
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.LiveParking
import com.curbspot.app.domain.model.LocationFix
import com.curbspot.app.domain.model.ParkingSession
import com.curbspot.app.domain.model.PlaceKind
import com.curbspot.app.domain.model.SavedPlace
import com.curbspot.app.domain.model.Place
import com.curbspot.app.domain.model.StreetReport
import com.curbspot.app.domain.model.ThemeMode
import com.curbspot.app.domain.model.Vehicle
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/** The only street-data contract the UI knows about. */
interface StreetRepository {
    fun cities(): List<City>
    fun city(cityId: String): City

    /** The block the car is on, or null when the street there can't be identified. */
    suspend fun blockAt(cityId: String, point: GeoPoint): StreetReport?

    /** The block at a destination plus the blocks around it. The destination's block is first. */
    suspend fun search(
        cityId: String,
        destination: GeoPoint,
        streetName: String?,
        streetBearing: Double? = null,
    ): List<StreetReport>
    suspend fun nearby(cityId: String, center: GeoPoint): List<StreetReport>
    suspend fun report(segmentId: String): StreetReport?

    suspend fun findStreet(cityId: String, query: String): StreetReport?

    /** Dates on which alternate-side cleaning is suspended. */
    suspend fun suspendedDates(cityId: String): Set<LocalDate>
}

interface SessionRepository {
    val active: Flow<ParkingSession?>
    val all: Flow<List<ParkingSession>>
    suspend fun activeNow(): ParkingSession?
    suspend fun get(id: Long): ParkingSession?

    /** Inserts only if nothing is active; returns the new id, or null if a session is already running. */
    suspend fun insertIfIdle(session: ParkingSession): Long?
    suspend fun update(session: ParkingSession)
    suspend fun delete(id: Long)
}

interface FavoritesRepository {
    val favorites: Flow<List<Favorite>>
    suspend fun get(id: Long): Favorite?
    suspend fun add(favorite: Favorite): Long
    suspend fun remove(id: Long)
    suspend fun markAlerted(id: Long, at: Instant)
}

interface VehicleRepository {
    val vehicle: Flow<Vehicle?>
    suspend fun save(vehicle: Vehicle)
    suspend fun clear()
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun current(): AppSettings
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setCity(cityId: String)
    suspend fun setLeadTimes(cleaningMinutes: Int, expiryMinutes: Int)
    suspend fun setNearbyAlerts(enabled: Boolean)
    suspend fun setCarDevice(address: String?, name: String?)
    suspend fun setVehicleType(type: VehicleType?)
    suspend fun setTourSeen(seen: Boolean)
}

interface SavedPlacesRepository {
    /** Home then Work, leaving out whichever is not set. */
    val places: Flow<List<SavedPlace>>
    suspend fun save(place: SavedPlace)
    suspend fun clear(kind: PlaceKind)
}

interface TrafficDirectionRepository {
    /** One-way streets near [center]. Empty where there is no data or no connection. */
    suspend fun oneWayStreets(center: GeoPoint, radiusMeters: Int): List<OneWayStreet>

    /**
     * The point on the street nearest to an address, preferring a street running along [axis].
     * Null where there is no data or no connection.
     */
    suspend fun curbPoint(point: GeoPoint, axis: Double?): GeoPoint?

    /**
     * Where to draw a vehicle parked at [point]: turned to run along the street and, when [side] is
     * known, moved against that curb. Null where the street's line is not known.
     */
    suspend fun parkedPlace(point: GeoPoint, heading: Double, side: StreetSide?): ParkedPlace? = null

    /**
     * Where [point] is in words, such as "In front of 238 Pulaski St", from the nearest recorded
     * building addresses. Null where there is no data or no connection.
     */
    suspend fun nearestAddress(point: GeoPoint, side: StreetSide?): String? = null
}

interface LiveParkingRepository {
    /** Observed availability near [point]. Never throws for a missing connection or feed. */
    suspend fun around(cityId: String, point: GeoPoint): LiveParking
}

interface GeocodingRepository {
    suspend fun find(query: String, city: City): Place?
    suspend fun describe(point: GeoPoint): String?

    /** The street at [point], with its direction if that can be worked out, or null if unknown. */
    suspend fun streetAt(point: GeoPoint, city: City): Place?
}

interface LocationRepository {
    fun hasPermission(): Boolean
    suspend fun current(): LocationFix?

    /** New fixes for as long as the flow is collected. */
    fun updates(): Flow<LocationFix>
}

interface ReminderScheduler {
    fun scheduleExpiry(sessionId: Long, at: Instant)
    fun scheduleCleaning(sessionId: Long, at: Instant, cleaningStart: Instant)
    fun cancel(sessionId: Long)
}

interface SessionNotifier {
    fun showOngoing(session: ParkingSession)
    fun expiring(session: ParkingSession)
    /** A warning that the car has to move at [start]. */
    fun cleaning(session: ParkingSession, start: Instant, reason: MoveReason)
    fun clear(sessionId: Long)
}

interface GeofenceController {
    /** Makes the registered geofences match [favorites]. A no-op without location permissions. */
    suspend fun sync(favorites: List<Favorite>, enabled: Boolean)
}

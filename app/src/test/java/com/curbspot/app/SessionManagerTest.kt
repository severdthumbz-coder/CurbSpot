package com.curbspot.app

import com.curbspot.app.domain.logic.MoveReason
import com.curbspot.app.domain.model.VehicleType
import com.curbspot.app.domain.repository.GeocodingRepository
import com.curbspot.app.domain.repository.FavoritesRepository
import com.curbspot.app.domain.model.Place
import com.curbspot.app.domain.model.Favorite
import com.curbspot.app.domain.PlaceholderNameRepair
import com.curbspot.app.domain.ParkingSessionManager
import com.curbspot.app.domain.model.AppSettings
import com.curbspot.app.domain.model.City
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.ParkingSession
import com.curbspot.app.domain.model.StreetReport
import com.curbspot.app.domain.model.ThemeMode
import com.curbspot.app.domain.repository.ReminderScheduler
import com.curbspot.app.domain.repository.SessionNotifier
import com.curbspot.app.domain.repository.SessionRepository
import com.curbspot.app.domain.repository.SettingsRepository
import com.curbspot.app.domain.repository.StreetRepository
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionManagerTest {

    private val now = Instant.parse("2026-03-02T12:00:00Z")

    private class Sessions : SessionRepository {
        val rows = MutableStateFlow<List<ParkingSession>>(emptyList())
        override val active: Flow<ParkingSession?> = rows.map { list -> list.firstOrNull { it.isActive } }
        override val all: Flow<List<ParkingSession>> = rows
        override suspend fun activeNow() = rows.value.firstOrNull { it.isActive }
        override suspend fun get(id: Long) = rows.value.firstOrNull { it.id == id }
        override suspend fun insertIfIdle(session: ParkingSession): Long? {
            if (activeNow() != null) return null
            val id = rows.value.size + 1L
            rows.value += session.copy(id = id)
            return id
        }
        override suspend fun update(session: ParkingSession) {
            rows.value = rows.value.map { if (it.id == session.id) session else it }
        }
        override suspend fun delete(id: Long) {
            rows.value = rows.value.filterNot { it.id == id }
        }
    }

    private class Scheduler : ReminderScheduler {
        var expiry: Instant? = null
        override fun scheduleExpiry(sessionId: Long, at: Instant) { expiry = at }
        var moveBy: Instant? = null
        override fun scheduleCleaning(sessionId: Long, at: Instant, cleaningStart: Instant) { moveBy = cleaningStart }
        override fun cancel(sessionId: Long) {
            expiry = null
            moveBy = null
        }
    }

    private class Notifier : SessionNotifier {
        var expiryAlerts = 0
        override fun showOngoing(session: ParkingSession) = Unit
        override fun expiring(session: ParkingSession) { expiryAlerts++ }
        override fun cleaning(session: ParkingSession, start: Instant, reason: MoveReason) = Unit
        override fun clear(sessionId: Long) = Unit
    }

    private object Settings : SettingsRepository {
        override suspend fun setTourSeen(seen: Boolean) = Unit
        override val settings = MutableStateFlow(AppSettings())
        override suspend fun current() = settings.value
        override suspend fun setThemeMode(mode: ThemeMode) = Unit
        override suspend fun setCity(cityId: String) = Unit
        override suspend fun setLeadTimes(cleaningMinutes: Int, expiryMinutes: Int) = Unit
        override suspend fun setNearbyAlerts(enabled: Boolean) = Unit
        override suspend fun setCarDevice(address: String?, name: String?) = Unit
        override suspend fun setVehicleType(type: VehicleType?) = Unit
    }

    private object Streets : StreetRepository {
        override suspend fun blockAt(cityId: String, point: GeoPoint) = null
        override fun cities(): List<City> = emptyList()
        override fun city(cityId: String) = City(cityId, "New York", GeoPoint(40.0, -74.0), "America/New_York")
        override suspend fun search(cityId: String, destination: GeoPoint, streetName: String?, streetBearing: Double?) =
            emptyList<StreetReport>()
        override suspend fun nearby(cityId: String, center: GeoPoint) = emptyList<StreetReport>()
        override suspend fun report(segmentId: String): StreetReport? = null
        override suspend fun findStreet(cityId: String, query: String): StreetReport? = null
        override suspend fun suspendedDates(cityId: String) = emptySet<LocalDate>()
    }

    private val sessions = Sessions()
    private val scheduler = Scheduler()
    private val notifier = Notifier()
    private val manager = ParkingSessionManager(
        sessions, Streets, Settings, scheduler, notifier, Clock.fixed(now, ZoneOffset.UTC),
    )

    private val draft = ParkingSession(
        segmentId = null, cityId = "nyc", address = "Court Street", location = GeoPoint(40.0, -74.0),
        accuracyMeters = null, side = null, parkingZoneId = null, timeZoneId = "America/New_York",
        startedAt = now, expectedEndAt = now.plusSeconds(3600), endedAt = null, costCents = 0,
        cleaningWindows = emptyList(),
    )

    @Test fun `a temporary sign is warned about even after a later warning`() = runBlocking {
        val later = now.plusSeconds(7200)
        manager.start(draft.copy(cleaningNotifiedFor = later))
        manager.setTemporarySign(now.plusSeconds(1800))
        assertEquals(now.plusSeconds(1800), scheduler.moveBy)
        manager.setTemporarySign(null)
        assertNull(scheduler.moveBy)
    }

    @Test fun `only one session can be active`() = runBlocking {
        assertNotNull(manager.start(draft))
        assertNull(manager.start(draft))
        assertEquals(now.plusSeconds(3000), scheduler.expiry)
    }

    @Test fun `expiry alert fires once and extending re-arms it`() = runBlocking {
        val id = manager.start(draft)!!
        manager.onExpiryAlarm(id)
        manager.onExpiryAlarm(id)
        assertEquals(1, notifier.expiryAlerts)
        manager.extend(30)
        assertEquals(now.plusSeconds(3600 + 1800 - 600), scheduler.expiry)
    }

    @Test fun `note and photo are kept and the files removed with the session`() = runBlocking {
        val id = manager.start(draft)!!
        val first = File.createTempFile("spot", ".jpg")
        val second = File.createTempFile("spot", ".jpg")
        manager.setNote(id, "  Level 2  ")
        manager.setPhoto(id, first.path)
        manager.setPhoto(id, second.path)
        assertEquals("Level 2", sessions.get(id)!!.note)
        assertTrue(!first.exists() && second.exists())
        manager.delete(id)
        assertNotNull(sessions.get(id))
        manager.end(null)
        manager.delete(id)
        assertNull(sessions.get(id))
        assertTrue(!second.exists())
    }

    @Test fun `ending stores the cost and cancels alarms`() = runBlocking {
        val id = manager.start(draft)!!
        manager.end(725)
        assertNull(scheduler.expiry)
        assertNull(sessions.activeNow())
        assertEquals(725L, sessions.get(id)!!.costCents)
    }

    @Test fun `ending at a set time records that time, within the stay`() = runBlocking {
        // The clock reads `now`, and the session started then, so only an earlier end is out of range.
        val first = manager.start(draft.copy(startedAt = now.minusSeconds(7200)))!!
        manager.end(null, now.minusSeconds(3600))
        assertEquals(now.minusSeconds(3600), sessions.get(first)!!.endedAt)
        assertNull(scheduler.expiry)

        val second = manager.start(draft.copy(startedAt = now.minusSeconds(7200)))!!
        manager.end(null, now.plusSeconds(600))
        assertEquals(now, sessions.get(second)!!.endedAt)

        val third = manager.start(draft.copy(startedAt = now.minusSeconds(7200)))!!
        manager.end(null, now.minusSeconds(9000))
        assertEquals(now.minusSeconds(7200), sessions.get(third)!!.endedAt)
    }

    @Test fun `saved placeholder names are replaced once the street is known`() = runBlocking {
        val id = manager.start(draft.copy(address = "Demo street (destination block)"))!!
        val saved = MutableStateFlow(listOf(Favorite(1, null, "nyc", "Demo street (sample)", draft.location, now)))
        val favorites = object : FavoritesRepository {
            override val favorites = saved
            override suspend fun get(id: Long) = saved.value.firstOrNull { it.id == id }
            override suspend fun add(favorite: Favorite): Long {
                saved.value = saved.value.filterNot { it.id == favorite.id } + favorite
                return favorite.id
            }
            override suspend fun remove(id: Long) = Unit
            override suspend fun markAlerted(id: Long, at: Instant) = Unit
        }
        var street: String? = null
        val geocoder = object : GeocodingRepository {
            override suspend fun find(query: String, city: City): Place? = null
            override suspend fun describe(point: GeoPoint): String? = null
            override suspend fun streetAt(point: GeoPoint, city: City) = street?.let { Place(it, point, it) }
        }
        val repair = PlaceholderNameRepair(sessions, favorites, Streets, geocoder, manager)

        repair.run() // offline: nothing changes, so it can be retried
        assertEquals("Demo street (destination block)", sessions.get(id)!!.address)

        street = "Pulaski Street"
        repair.run()
        assertEquals("Pulaski Street (destination block)", sessions.get(id)!!.address)
        assertEquals("Pulaski Street (sample)", saved.value.single().label)
    }
}

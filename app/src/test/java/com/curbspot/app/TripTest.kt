package com.curbspot.app

import com.curbspot.app.data.repository.StreetRepositoryImpl
import com.curbspot.app.data.source.mock.MockCurbRulesSource
import com.curbspot.app.data.source.mock.MockGeometrySource
import com.curbspot.app.data.source.mock.MockOccupancySource
import com.curbspot.app.data.source.mock.MockRoadAttributesSource
import com.curbspot.app.data.source.mock.MockStreetWorksSource
import com.curbspot.app.domain.HeadingTracker
import com.curbspot.app.domain.TripAnnouncer
import com.curbspot.app.domain.logic.Approach
import com.curbspot.app.domain.logic.StreetDirections
import com.curbspot.app.domain.logic.StreetSnap
import com.curbspot.app.domain.model.ApproachStage
import com.curbspot.app.domain.model.City
import com.curbspot.app.domain.model.Destination
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.LiveParking
import com.curbspot.app.domain.model.LocationFix
import com.curbspot.app.domain.model.ParkingSession
import com.curbspot.app.domain.model.Place
import com.curbspot.app.domain.model.Trip
import com.curbspot.app.domain.repository.GeocodingRepository
import com.curbspot.app.domain.repository.LiveParkingRepository
import com.curbspot.app.domain.repository.LocationRepository
import com.curbspot.app.domain.repository.SessionRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripTest {

    private val now = Instant.parse("2026-12-13T12:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val target = GeoPoint(40.7800, -73.9800)

    private fun south(meters: Double, accuracy: Float = 5f) =
        LocationFix(StreetDirections.move(target, 180.0, meters), accuracy)

    @Test
    fun `each approach stage is due once`() {
        assertNull(Approach.due(2000.0, emptySet()))
        assertEquals(ApproachStage.NEAR, Approach.due(700.0, emptySet()))
        assertNull(Approach.due(700.0, setOf(ApproachStage.NEAR)))
        assertEquals(ApproachStage.THERE, Approach.due(100.0, setOf(ApproachStage.NEAR)))
        // Starting next to the destination gives only the arrival.
        assertEquals(ApproachStage.THERE, Approach.due(100.0, emptySet()))
        assertNull(Approach.due(100.0, setOf(ApproachStage.THERE)))
    }

    @Test
    fun `gps noise does not turn the vehicle`() {
        val (anchor, heading) = Approach.movement(target, StreetDirections.move(target, 90.0, 3.0), 10.0)
        assertEquals(target, anchor)
        assertEquals(10.0, heading!!, 0.0)
        val (_, turned) = Approach.movement(target, StreetDirections.move(target, 90.0, 30.0), 10.0)
        assertEquals(90.0, turned!!, 0.5)
    }

    @Test
    fun `distances read in miles then feet`() {
        assertEquals("1.0 mi", Approach.distanceText(1609.344))
        assertEquals("500 ft", Approach.distanceText(150.0))
    }

    @Test
    fun `an address snaps to the street running the right way`() {
        val eastWest = listOf(
            StreetDirections.move(GeoPoint(40.7802, -73.9800), 270.0, 100.0),
            StreetDirections.move(GeoPoint(40.7802, -73.9800), 90.0, 100.0),
        )
        val northSouth = listOf(GeoPoint(40.7790, -73.98012), GeoPoint(40.7810, -73.98012))
        val lines = listOf(eastWest, northSouth)
        val snapped = StreetSnap.nearestPoint(target, lines, axis = 90.0)!!
        assertEquals(40.7802, snapped.lat, 1e-6)
        assertEquals(-73.98, snapped.lng, 1e-6)
        // With no direction known the closer street wins.
        assertEquals(-73.98012, StreetSnap.nearestPoint(target, lines, axis = null)!!.lng, 1e-6)
        assertNull(StreetSnap.nearestPoint(target, lines, axis = null, maxMeters = 5.0))
    }

    private class Sessions : SessionRepository {
        val current = MutableStateFlow<ParkingSession?>(null)
        override val active: Flow<ParkingSession?> = current
        override val all: Flow<List<ParkingSession>> = MutableStateFlow(emptyList())
        override suspend fun activeNow() = current.value
        override suspend fun get(id: Long): ParkingSession? = null
        override suspend fun insertIfIdle(session: ParkingSession): Long? = null
        override suspend fun update(session: ParkingSession) = Unit
        override suspend fun delete(id: Long) = Unit
    }

    private class Heard : TripAnnouncer {
        val trips = mutableListOf<Trip>()
        val alerts = mutableListOf<Pair<ApproachStage, String>>()
        override fun progress(trip: Trip) {
            trips += trip
        }
        override fun alert(trip: Trip, stage: ApproachStage, parking: String) {
            alerts += stage to parking
        }
    }

    private val streets = StreetRepositoryImpl(
        MockGeometrySource(),
        MockOccupancySource(),
        MockCurbRulesSource(),
        MockStreetWorksSource(),
        MockRoadAttributesSource(),
        object : GeocodingRepository {
            override suspend fun find(query: String, city: City): Place? = null
            override suspend fun describe(point: GeoPoint): String? = null
            override suspend fun streetAt(point: GeoPoint, city: City): Place? = null
        },
        NoTraffic,
        clock,
    )

    private fun tracker(sessions: Sessions, fixes: suspend () -> List<LocationFix>) = HeadingTracker(
        object : LocationRepository {
            override fun hasPermission() = true
            override suspend fun current(): LocationFix? = null
            override fun updates(): Flow<LocationFix> = flow {
                fixes().forEach { emit(it) }
                awaitCancellation()
            }
        },
        streets,
        sessions,
        clock,
        object : LiveParkingRepository {
            override suspend fun around(cityId: String, point: GeoPoint) = LiveParking.NotCovered
        },
    )

    private suspend fun destination(): Destination {
        val reports = streets.search("nyc", target, "West 80th Street", 119.0)
        return Destination("nyc", "Museum", target, reports.map { it.segment.id })
    }

    @Test
    fun `a drive alerts on approach and ends on arrival`() = runBlocking {
        val heard = Heard()
        val tracker = tracker(Sessions()) {
            listOf(south(2000.0), south(700.0), south(600.0), south(40.0, accuracy = 900f), south(100.0))
        }
        tracker.start(destination())
        withTimeout(5_000) { tracker.follow(heard) }

        assertEquals(listOf(ApproachStage.NEAR, ApproachStage.THERE), heard.alerts.map { it.first })
        assertTrue(heard.alerts.first().second.contains("West 80th Street"))
        assertTrue(heard.alerts.first().second.endsWith("Simulated estimate."))
        // The rough fix was ignored.
        assertEquals(4, heard.trips.size)
        assertEquals(0.0, heard.trips.last().heading!!, 1.0)
        assertNull(tracker.trip.value)
    }

    @Test
    fun `stopping ends the drive`() = runBlocking {
        lateinit var tracker: HeadingTracker
        tracker = tracker(Sessions()) {
            tracker.stop()
            emptyList()
        }
        tracker.start(destination())
        withTimeout(5_000) { tracker.follow(Heard()) }
        assertNull(tracker.trip.value)
    }

    @Test
    fun `saving a spot ends the drive`() = runBlocking {
        val sessions = Sessions()
        val tracker = tracker(sessions) {
            sessions.current.value = ParkingSession(
                segmentId = null, cityId = "nyc", address = "x", location = target, accuracyMeters = null,
                side = null, parkingZoneId = null, timeZoneId = "America/New_York", startedAt = now,
                expectedEndAt = now.plusSeconds(3600), endedAt = null, costCents = 0, cleaningWindows = emptyList(),
            )
            emptyList()
        }
        tracker.start(destination())
        assertNotNull(tracker.trip.value)
        withTimeout(5_000) { tracker.follow(Heard()) }
        assertNull(tracker.trip.value)
    }
}

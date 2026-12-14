package com.curbspot.app

import org.junit.Assert.assertFalse
import com.curbspot.app.domain.logic.VehicleFacing.View
import com.curbspot.app.domain.logic.VehicleFacing.Pose
import com.curbspot.app.domain.logic.ShareMessage
import com.curbspot.app.domain.model.OneWayStreet
import com.curbspot.app.domain.logic.TrafficArrows
import com.curbspot.app.domain.logic.VehicleFacing
import com.curbspot.app.domain.model.City
import com.curbspot.app.domain.model.Place
import com.curbspot.app.domain.repository.GeocodingRepository
import com.curbspot.app.domain.repository.TrafficDirectionRepository
import com.curbspot.app.data.repository.StreetRepositoryImpl
import com.curbspot.app.data.source.mock.MockCurbRulesSource
import com.curbspot.app.data.source.mock.MockGeometrySource
import com.curbspot.app.data.source.mock.MockOccupancySource
import com.curbspot.app.data.source.mock.MockRoadAttributesSource
import com.curbspot.app.data.source.mock.MockStreetWorksSource
import com.curbspot.app.domain.logic.AvailabilityEstimator
import com.curbspot.app.domain.logic.CurbSchedule
import com.curbspot.app.domain.logic.Geo
import com.curbspot.app.domain.logic.HistoryFilter
import com.curbspot.app.domain.logic.HistoryQuery
import com.curbspot.app.domain.logic.HistorySort
import com.curbspot.app.domain.logic.Money
import com.curbspot.app.domain.logic.NearbyAlertPolicy
import com.curbspot.app.domain.logic.ReminderPlanner
import com.curbspot.app.domain.logic.StreetDirections
import com.curbspot.app.domain.logic.Vin
import com.curbspot.app.domain.logic.bestFix
import com.curbspot.app.domain.model.AlternateSideRule
import com.curbspot.app.domain.model.ConstructionNotice
import com.curbspot.app.domain.model.Favorite
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.LocationFix
import com.curbspot.app.domain.model.ParkingSession
import com.curbspot.app.domain.model.SideCapacity
import com.curbspot.app.domain.model.StreetSegment
import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.model.WeeklyWindow
import com.curbspot.app.domain.repository.LocationRepository
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainTest {

    private val zone = ZoneId.of("America/New_York")

    /** 2026-03-02 is a Monday. */
    private fun at(month: Int, day: Int, hour: Int, minute: Int = 0): Instant =
        ZonedDateTime.of(2026, month, day, hour, minute, 0, 0, zone).toInstant()

    private val monday = WeeklyWindow(setOf(DayOfWeek.MONDAY), LocalTime.of(8, 30), LocalTime.of(10, 0))

    private fun session(
        start: Instant,
        end: Instant = start.plus(Duration.ofHours(2)),
        address: String = "Court Street",
        cost: Long = 0,
        ended: Instant? = null,
        windows: List<WeeklyWindow> = emptyList(),
    ) = ParkingSession(
        segmentId = null, cityId = "nyc", address = address, location = GeoPoint(40.0, -74.0),
        accuracyMeters = 5f, side = StreetSide.NORTH, parkingZoneId = null, timeZoneId = zone.id,
        startedAt = start, expectedEndAt = end, endedAt = ended, costCents = cost, cleaningWindows = windows,
    )

    @Test fun `recommendation never picks a side that is closed for construction`() {
        val segment = StreetSegment(
            id = "s", cityId = "nyc", streetName = "Melrose Avenue", blockLabel = "block",
            location = GeoPoint(40.8, -73.9),
            sides = listOf(SideCapacity(StreetSide.EAST, 23), SideCapacity(StreetSide.WEST, 18)),
            // West is cleaned later than East, so on cleaning rules alone West would win.
            alternateSide = listOf(
                AlternateSideRule(StreetSide.EAST, monday),
                AlternateSideRule(StreetSide.WEST, monday.copy(days = setOf(DayOfWeek.FRIDAY))),
            ),
            restrictions = emptyList(),
            construction = listOf(
                ConstructionNotice(
                    "Works", setOf(StreetSide.WEST),
                    LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31),
                ),
            ),
            signs = emptyList(), schoolParking = emptyList(), speedLimitMph = 25, speedBumps = 0,
            publicParking = null,
        )
        val now = at(3, 3, 12)
        val estimate = AvailabilityEstimator.estimate(segment, emptyMap(), now, zone)
        assertEquals(listOf(StreetSide.EAST), estimate.usableSides)
        val side = CurbSchedule.recommendedSide(estimate.usableSides, segment.alternateSide, now, zone)
        assertEquals(StreetSide.EAST, side)
    }

    @Test fun `each side is on the right in one direction and the left in the other`() {
        assertEquals("On your right heading north, on your left heading south", StreetSide.EAST.drivingHint)
        assertEquals("On your right heading west, on your left heading east", StreetSide.NORTH.drivingHint)
    }

    @Test fun `sides follow the direction the street runs, not its name`() = runBlocking {
        val geometry = MockGeometrySource()
        suspend fun first(bearing: Double?) = geometry
            .blocksAround("nyc", GeoPoint(40.6665, -73.8860), "New Lots Avenue", bearing)
            .first()
        // New Lots Avenue is an avenue that runs roughly east-west.
        assertEquals(listOf(StreetSide.NORTH, StreetSide.SOUTH), first(65.0).sides.map { it.side })
        assertEquals(listOf(StreetSide.NORTH, StreetSide.SOUTH), first(245.0).sides.map { it.side })
        assertEquals(listOf(StreetSide.EAST, StreetSide.WEST), first(29.0).sides.map { it.side })
        assertTrue(first(65.0).sidesVerified)
        assertTrue(!first(null).sidesVerified)
    }

    @Test fun `neighbouring blocks lie along the street`() = runBlocking {
        val origin = GeoPoint(40.6950, -73.9420)
        val blocks = MockGeometrySource().blocksAround("nyc", origin, "Pulaski Street", 250.0)
        assertEquals(
            listOf("about 120 m east", "about 120 m west", "about 240 m east", "about 240 m west"),
            blocks.drop(1).take(4).map { it.blockLabel },
        )
        for (block in blocks.drop(1).take(4)) {
            val line = StreetDirections.bearing(origin, block.location) % 180
            assertEquals(70.0, line, 1.0)
        }
        assertTrue(blocks[1].location.lng > origin.lng)
    }

    @Test fun `blocks saved before directions were recorded still open`() = runBlocking {
        val block = MockGeometrySource().block("gen|nyc|40.69500|-73.94200|Pulaski Street|destination block")
        assertEquals("gen|nyc|40.69500|-73.94200|Pulaski Street|destination block", block?.id)
        assertTrue(!block!!.sidesVerified)
    }

    @Test fun `bearings and the Manhattan grid`() {
        val start = GeoPoint(40.7, -74.0)
        assertEquals(0.0, StreetDirections.bearing(start, GeoPoint(40.701, -74.0)), 0.1)
        assertEquals(90.0, StreetDirections.bearing(start, GeoPoint(40.7, -73.999)), 0.1)
        assertEquals(false, StreetDirections.runsEastWest(StreetDirections.manhattanBearing("Amsterdam Avenue")!!))
        assertEquals(true, StreetDirections.runsEastWest(StreetDirections.manhattanBearing("West 72nd Street")!!))
        assertNull(StreetDirections.manhattanBearing("Court Street"))
    }

    @Test fun `sampling keeps the most accurate fix and stops after the window`() = runBlocking {
        fun fix(accuracy: Float?) = LocationFix(GeoPoint(40.0, -74.0), accuracy)
        val repository = object : LocationRepository {
            override fun hasPermission() = true
            override suspend fun current(): LocationFix? = fix(99f)
            override fun updates() = flow {
                emit(fix(30f))
                emit(fix(6f))
                emit(fix(18f))
                emit(fix(null))
                awaitCancellation()
            }
        }
        val seen = mutableListOf<Float?>()
        val best = repository.bestFix(200) { seen.add(it.accuracyMeters) }
        assertEquals(6f, best?.accuracyMeters)
        assertEquals(listOf<Float?>(30f, 6f, 6f, 6f), seen)
        val silent = object : LocationRepository by repository {
            override fun updates() = emptyFlow<LocationFix>()
        }
        assertEquals(99f, silent.bestFix(50)?.accuracyMeters)
    }

    @Test fun `next cleaning is the coming Monday`() {
        val next = CurbSchedule.nextStartingAfter(listOf(monday), at(3, 3, 12), zone)
        assertEquals(at(3, 9, 8, 30), next?.start)
    }

    @Test fun `next cleaning keeps wall clock time across spring forward`() {
        // US clocks move forward on 2026-03-08.
        val next = CurbSchedule.nextStartingAfter(listOf(monday), at(3, 7, 12), zone)!!
        assertEquals(LocalTime.of(8, 30), next.start.atZone(zone).toLocalTime())
    }

    @Test fun `suspended date is skipped`() {
        val skipped = at(3, 9, 0).atZone(zone).toLocalDate()
        val next = CurbSchedule.nextStartingAfter(listOf(monday), at(3, 3, 12), zone, setOf(skipped))
        assertEquals(at(3, 16, 8, 30), next?.start)
    }

    @Test fun `overnight window stays active after midnight`() {
        val night = WeeklyWindow(setOf(DayOfWeek.MONDAY), LocalTime.of(23, 0), LocalTime.of(2, 0))
        assertNotNull(CurbSchedule.activeAt(listOf(night), at(3, 3, 1), zone))
        assertNull(CurbSchedule.activeAt(listOf(night), at(3, 3, 3), zone))
    }

    @Test fun `windows survive the storage round trip`() {
        val windows = listOf(monday, monday.copy(days = setOf(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY)))
        assertEquals(windows, CurbSchedule.decode(CurbSchedule.encode(windows)))
        assertTrue(CurbSchedule.decode("").isEmpty())
    }

    @Test fun `cleaning reminder is one lead time early`() {
        val s = session(at(3, 1, 12), windows = listOf(monday))
        val reminder = ReminderPlanner.cleaning(s, at(3, 1, 12), 60, emptySet())!!
        assertEquals(at(3, 2, 7, 30), reminder.triggerAt)
        assertEquals(at(3, 2, 8, 30), reminder.eventAt)
    }

    @Test fun `parking during cleaning warns immediately then moves to next week`() {
        val now = at(3, 2, 9)
        val s = session(now, windows = listOf(monday))
        val first = ReminderPlanner.cleaning(s, now, 60, emptySet())!!
        assertEquals(now, first.triggerAt)
        val second = ReminderPlanner.cleaning(s.copy(cleaningNotifiedFor = first.eventAt), now, 60, emptySet())!!
        assertEquals(at(3, 9, 8, 30), second.eventAt)
    }

    @Test fun `early warning is not repeated for the same window`() {
        val now = at(3, 2, 8)
        val s = session(now, windows = listOf(monday)).copy(cleaningNotifiedFor = at(3, 2, 8, 30))
        assertEquals(at(3, 9, 8, 30), ReminderPlanner.cleaning(s, now, 60, emptySet())!!.eventAt)
    }

    @Test fun `expiry reminder handles short and overdue sessions`() {
        val now = at(3, 2, 12)
        val short = session(now, end = now.plusSeconds(300))
        assertEquals(now, ReminderPlanner.expiry(short, now, 10)!!.triggerAt)
        assertNull(ReminderPlanner.expiry(short, now.plusSeconds(600), 10))
        assertNull(ReminderPlanner.expiry(short.copy(expiryNotified = true), now, 10))
    }

    @Test fun `vin format`() {
        assertNull(Vin.error("1hgcm82633a004352"))
        assertNotNull(Vin.error("1HGCM82633A00435"))
        assertNotNull(Vin.error("1HGCM82633A00435O"))
        assertNotNull(Vin.error("1HGCM82633A00435!"))
    }

    @Test fun `money parsing`() {
        assertEquals(0L, Money.parseCents(""))
        assertEquals(1250L, Money.parseCents("12.5"))
        assertEquals(1250L, Money.parseCents("$12,50"))
        assertNull(Money.parseCents("-1"))
        assertNull(Money.parseCents("1.234"))
        assertNull(Money.parseCents("."))
        assertEquals("$12.05", Money.format(1205))
    }

    @Test fun `history sorts, searches and totals`() {
        val a = session(at(2, 10, 9), address = "Bedford Avenue", cost = 500, ended = at(2, 10, 10))
        val b = session(at(3, 1, 9), address = "Amsterdam Avenue", cost = 250, ended = at(3, 1, 10))
        val active = session(at(3, 2, 9), cost = 100)
        val all = listOf(a, b, active)
        val now = at(3, 2, 12)
        assertEquals(listOf(b, a), HistoryQuery.apply(all, HistoryFilter(), now, zone))
        assertEquals(listOf(b, a), HistoryQuery.apply(all, HistoryFilter(sort = HistorySort.LOCATION), now, zone))
        assertEquals(listOf(a), HistoryQuery.apply(all, HistoryFilter(query = "bedford"), now, zone))
        val spend = HistoryQuery.spend(all, now, zone)
        assertEquals(850L, spend.totalCents)
        assertEquals(350L, spend.thisMonthCents)
        assertEquals(listOf(500L, 750L, 850L), spend.cumulative.map { it.totalCents })
    }

    @Test fun `nearby alert respects cooldown and existing parking`() {
        val now = at(3, 2, 12)
        val favorite = Favorite(1, null, "nyc", "Home", GeoPoint(40.0, -74.0), now)
        assertTrue(NearbyAlertPolicy.shouldAlert(favorite, null, now))
        assertTrue(!NearbyAlertPolicy.shouldAlert(favorite.copy(lastAlertAt = now.minusSeconds(60)), null, now))
        assertTrue(!NearbyAlertPolicy.shouldAlert(favorite, session(now), now))
    }

    @Test fun `distance and marker colour`() {
        assertEquals(1112.0, Geo.distanceMeters(GeoPoint(40.0, -74.0), GeoPoint(40.01, -74.0)), 2.0)
        assertEquals(0f, AvailabilityEstimator.markerHue(0), 0f)
        assertEquals(60f, AvailabilityEstimator.markerHue(3), 0f)
        assertEquals(120f, AvailabilityEstimator.markerHue(40), 0f)
    }

    @Test fun `mock repository is deterministic and internally consistent`() = runBlocking {
        val repository = StreetRepositoryImpl(
            MockGeometrySource(), MockOccupancySource(), MockCurbRulesSource(), MockStreetWorksSource(),
            MockRoadAttributesSource(), geocoder("Pulaski Street"), NoTraffic, Clock.fixed(at(3, 2, 9), ZoneOffset.UTC),
        )
        for (city in repository.cities()) {
            val reports = repository.search(city.id, city.center, "Test | Street")
            assertTrue(reports.size >= 5)
            assertEquals(reports.size, reports.map { it.segment.id }.toSet().size)
            for (report in reports) {
                assertEquals(report, repository.report(report.segment.id))
                assertEquals(report.estimate.sides.sumOf { it.estimatedSpots }, report.estimate.totalSpots)
                assertTrue(report.estimate.probability in 0.0..0.97)
                assertTrue(report.estimate.sides.all { it.blockedReason == null || it.estimatedSpots == 0 })
            }
        }
        assertNull(repository.report("garbage"))
    }

    private fun geocoder(street: String?) = object : GeocodingRepository {
        override suspend fun find(query: String, city: City): Place? = null
        override suspend fun describe(point: GeoPoint): String? = null
        override suspend fun streetAt(point: GeoPoint, city: City): Place? =
            street?.let { Place(it, point, it, 90.0) }
    }

    private fun repository(street: String?) = StreetRepositoryImpl(
        MockGeometrySource(), MockOccupancySource(), MockCurbRulesSource(), MockStreetWorksSource(),
        MockRoadAttributesSource(), geocoder(street), NoTraffic, Clock.fixed(at(3, 2, 9), ZoneOffset.UTC),
    )

    @Test fun `the block under the car is found only where the street is known`() = runBlocking {
        val point = GeoPoint(40.6920, -73.9420)
        val located = object : GeocodingRepository {
            override suspend fun find(query: String, city: City): Place? = null
            override suspend fun describe(point: GeoPoint): String? = null
            override suspend fun streetAt(point: GeoPoint, city: City) = Place("x", point, "Dekalb Avenue", 80.0)
        }
        val repository = StreetRepositoryImpl(
            MockGeometrySource(), MockOccupancySource(), MockCurbRulesSource(), MockStreetWorksSource(),
            MockRoadAttributesSource(), located, NoTraffic, Clock.fixed(at(3, 2, 9), ZoneOffset.UTC),
        )
        val block = repository.blockAt("nyc", point)!!.segment
        assertEquals("Dekalb Avenue", block.streetName)
        assertEquals(listOf(StreetSide.NORTH, StreetSide.SOUTH), block.sides.map { it.side })
        assertNull(repository(null).blockAt("nyc", point))
    }

    @Test fun `browsing names the real street, never a placeholder`() = runBlocking {
        val point = GeoPoint(40.6950, -73.9420)
        val named = repository("Pulaski Street").nearby("nyc", point)
        assertEquals("Pulaski Street", named.first().segment.streetName)
        val unknown = repository(null).nearby("nyc", point)
        assertEquals("Unnamed street", unknown.first().segment.streetName)
        val old = "gen|nyc|40.69500|-73.94200|Demo street|destination block|-"
        assertEquals("Pulaski Street", repository("Pulaski Street").report(old)?.segment?.streetName)
    }

    @Test fun `vehicles face the direction of traffic on their side`() {
        assertEquals(270.0, VehicleFacing.heading(StreetSide.NORTH, null, false), 0.0)
        assertEquals(90.0, VehicleFacing.heading(StreetSide.NORTH, null, true), 0.0)
        // A Manhattan cross street runs at 119 degrees, an avenue at 29.
        val cross = "gen|nyc|40.77000|-73.98000|West 70th Street|destination block|119"
        assertEquals(299.0, VehicleFacing.heading(StreetSide.NORTH, cross, false), 0.0)
        assertEquals(119.0, VehicleFacing.heading(StreetSide.SOUTH, cross, false), 0.0)
        val avenue = "gen|nyc|40.77000|-73.98000|Amsterdam Avenue|destination block|29"
        assertEquals(29.0, VehicleFacing.heading(StreetSide.EAST, avenue, false), 0.0)
        assertEquals(209.0, VehicleFacing.heading(StreetSide.WEST, avenue, false), 0.0)
        assertEquals("north-west", VehicleFacing.compass(299.0))
        assertEquals("north", VehicleFacing.compass(359.0))
    }

    @Test fun `the drawing follows the heading`() {
        fun view(heading: Double) = VehicleFacing.view(heading)
        assertEquals(View(Pose.UP), view(0.0))
        assertEquals(View(Pose.SIDE_RIGHT), view(90.0))
        assertEquals(View(Pose.DOWN), view(180.0))
        assertEquals(View(Pose.SIDE_LEFT), view(270.0))
        // The Manhattan grid uses the straight drawings, tilted onto the street.
        assertEquals(View(Pose.UP, tilt = 29f), view(29.0))
        assertEquals(View(Pose.SIDE_RIGHT, tilt = 29f), view(119.0))
        assertEquals(View(Pose.DOWN, tilt = 29f), view(209.0))
        assertEquals(View(Pose.SIDE_LEFT, tilt = 29f), view(299.0))
        assertEquals(View(Pose.UP, tilt = -10f), view(350.0))
        // Near a diagonal the angled drawings are used.
        assertEquals(View(Pose.UP_RIGHT), view(45.0))
        assertEquals(View(Pose.DOWN_RIGHT), view(135.0))
        assertEquals(View(Pose.DOWN_LEFT), view(225.0))
        assertEquals(View(Pose.UP_LEFT), view(315.0))
    }

    @Test fun `a shared spot says where and until when`() {
        val start = Instant.parse("2026-12-13T23:00:00Z")
        val session = ParkingSession(
            segmentId = null, cityId = "nyc", address = "West 72nd Street", location = GeoPoint(40.7776, -73.979),
            accuracyMeters = null, side = StreetSide.NORTH, parkingZoneId = null, timeZoneId = "America/New_York",
            startedAt = start, expectedEndAt = start.plusSeconds(3600), endedAt = null, costCents = 0,
            cleaningWindows = emptyList(), note = "by the bank",
        )
        assertEquals(
            "My car is parked at West 72nd Street (north side)\n" +
                "https://www.google.com/maps/search/?api=1&query=40.777600,-73.979000\n" +
                "Parked Sun, Dec 13, 6:00 PM\nExpected until Sun, Dec 13, 7:00 PM\nNote: by the bank",
            ShareMessage.parked(session),
        )
        val ended = ShareMessage.parked(session.copy(endedAt = start.plusSeconds(60), note = ""))
        assertTrue(ended.startsWith("I parked at"))
        assertFalse(ended.contains("Expected"))
    }

    @Test fun `one-way data gives arrows and turns parked vehicles`() {
        // West 73rd Street, from the city's centerline: one-way westbound, stored "FT".
        val east = GeoPoint(40.779592, -73.981850)
        val west = GeoPoint(40.780498, -73.983980)
        val street = OneWayStreet(TrafficArrows.travelPath(listOf(east, west), "FT")!!)
        assertEquals(listOf(west, east), TrafficArrows.travelPath(listOf(east, west), "TF"))
        assertNull(TrafficArrows.travelPath(listOf(east, west), "TW"))

        val arrows = TrafficArrows.arrows(listOf(street), 50.0, east, 100)
        assertEquals(4, arrows.size)
        assertTrue(arrows.all { it.heading in 290.0..310.0 })
        assertEquals(1, TrafficArrows.arrows(listOf(street), 500.0, east, 100).size)

        val middle = GeoPoint(40.780045, -73.982915)
        val travel = TrafficArrows.travelHeadingNear(middle, 270.0, listOf(street))
        // Both curbs face with the traffic, so only the south side differs from two-way.
        assertEquals(false, VehicleFacing.reversedFor(StreetSide.NORTH, null, travel))
        assertEquals(true, VehicleFacing.reversedFor(StreetSide.SOUTH, null, travel))
        assertNull(TrafficArrows.travelHeadingNear(middle, 0.0, listOf(street)))
        assertNull(TrafficArrows.travelHeadingNear(GeoPoint(40.79, -73.98), 270.0, listOf(street)))
    }
}

/** No street data, as outside New York or offline. */
internal object NoTraffic : TrafficDirectionRepository {
    override suspend fun oneWayStreets(center: GeoPoint, radiusMeters: Int): List<OneWayStreet> = emptyList()
    override suspend fun curbPoint(point: GeoPoint, axis: Double?): GeoPoint? = null
}

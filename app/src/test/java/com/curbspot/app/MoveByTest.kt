package com.curbspot.app

import com.curbspot.app.domain.logic.NearAddress
import com.curbspot.app.domain.logic.AddressPoint
import com.curbspot.app.domain.logic.ReminderPlanner
import com.curbspot.app.domain.logic.MoveBy
import com.curbspot.app.domain.model.ParkingSession
import com.curbspot.app.domain.logic.ShareMessage
import com.curbspot.app.domain.logic.Geo
import com.curbspot.app.domain.model.StreetLine
import com.curbspot.app.domain.logic.TrafficArrows
import com.curbspot.app.data.repository.CurbDownload
import com.curbspot.app.data.repository.SignStore
import com.curbspot.app.domain.logic.CurbTerms
import com.curbspot.app.domain.logic.Hydrant
import com.curbspot.app.domain.logic.MoveByRules
import com.curbspot.app.domain.logic.MoveReason
import com.curbspot.app.domain.logic.NycCurb
import com.curbspot.app.domain.logic.SignRow
import com.curbspot.app.domain.logic.StreetDirections
import com.curbspot.app.domain.logic.SuspensionCalendar
import com.curbspot.app.domain.model.CurbBan
import com.curbspot.app.domain.model.CurbStretch
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.model.TimeLimit
import com.curbspot.app.domain.model.WeeklyWindow
import java.io.File
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoveByTest {
    private val zone = ZoneId.of("America/New_York")
    private fun at(day: Int, hour: Int, minute: Int = 0): Instant =
        LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant()

    private val weekdays = DayOfWeek.entries.filter { it <= DayOfWeek.FRIDAY }.toSet()
    // 14 December 2026 is a Monday.
    private val tuesdayCleaning = WeeklyWindow(setOf(DayOfWeek.TUESDAY), LocalTime.of(11, 0), LocalTime.of(12, 30))
    private val twoHours = TimeLimit(2, WeeklyWindow(weekdays, LocalTime.of(9, 0), LocalTime.of(19, 0)))

    private fun next(terms: CurbTerms, parked: Instant, now: Instant = parked, suspended: Set<LocalDate> = emptySet()) =
        MoveByRules.next(terms, parked, now, zone, suspended)

    @Test fun `cleaning sets the time`() {
        val move = next(CurbTerms(listOf(tuesdayCleaning)), at(14, 8))!!
        assertEquals(at(15, 11), move.at)
        assertEquals(MoveReason.CLEANING, move.reason)
    }

    @Test fun `a suspended day is skipped for cleaning only`() {
        val suspended = setOf(LocalDate.of(2026, 12, 15))
        assertEquals(at(22, 11), next(CurbTerms(listOf(tuesdayCleaning)), at(14, 8), suspended = suspended)!!.at)
        val ban = CurbTerms(emptyList(), bans = listOf(tuesdayCleaning))
        assertEquals(at(15, 11), next(ban, at(14, 8), suspended = suspended)!!.at)
    }

    @Test fun `a time limit counts from parking within its hours`() {
        val terms = CurbTerms(emptyList(), limits = listOf(twoHours))
        assertEquals(at(14, 12), next(terms, at(14, 10))!!.at)
        // Parked in the evening: the limit starts when its hours do next morning.
        assertEquals(at(15, 11), next(terms, at(14, 20))!!.at)
        // Too near the end to matter today.
        assertEquals(at(15, 11), next(terms, at(14, 18))!!.at)
        // Friday evening runs to Monday.
        assertEquals(at(21, 11), next(terms, at(18, 20))!!.at)
    }

    @Test fun `an overdue limit stays in the past`() {
        val terms = CurbTerms(emptyList(), limits = listOf(twoHours))
        assertEquals(at(14, 12), next(terms, at(14, 10), now = at(14, 15))!!.at)
    }

    @Test fun `a round the clock limit starts at once`() {
        val always = TimeLimit(24, MoveByRules.allDay(DayOfWeek.entries.toSet()))
        assertEquals(at(15, 10), next(CurbTerms(emptyList(), limits = listOf(always)), at(14, 10))!!.at)
    }

    @Test fun `terms need every sign on the side to have been read`() {
        val clean = CurbStretch(StreetSide.NORTH, 100, cleaning = listOf(tuesdayCleaning))
        val busStop = CurbStretch(StreetSide.NORTH, 60, bans = listOf(CurbBan("Bus stop", null)))
        assertEquals(
            CurbTerms(listOf(tuesdayCleaning)),
            MoveByRules.terms(listOf(clean, busStop), StreetSide.NORTH),
        )
        assertNull(MoveByRules.terms(listOf(clean, CurbStretch(StreetSide.NORTH, 20, unclear = true)), StreetSide.NORTH))
        assertNull(MoveByRules.terms(listOf(busStop), StreetSide.NORTH))
        assertNull(MoveByRules.terms(listOf(clean), StreetSide.SOUTH))
    }

    @Test fun `terms survive saving`() {
        val text = MoveByRules.encode(listOf(tuesdayCleaning), listOf(twoHours))
        assertEquals(listOf(tuesdayCleaning) to listOf(twoHours), MoveByRules.decode(text))
        assertEquals(emptyList<WeeklyWindow>() to emptyList<TimeLimit>(), MoveByRules.decode(MoveByRules.encode(emptyList(), emptyList())))
    }

    @Test fun `published holidays are the right weekdays`() {
        val year = SuspensionCalendar.nyc(2027)
        assertEquals(DayOfWeek.THURSDAY, LocalDate.of(2027, 11, 25).dayOfWeek)
        assert(LocalDate.of(2027, 11, 25) in year)
        assert(LocalDate.of(2026, 12, 25) in SuspensionCalendar.nyc(2026))
        assertEquals(42, SuspensionCalendar.nyc(2026).size)
        assertEquals(49, year.size)
    }

    private fun sign(distance: Int, x: Double) = SignRow(
        onStreet = "TEST STREET", fromStreet = "A AVENUE", toStreet = "B AVENUE", side = "N",
        description = "NO PARKING (SANITATION BROOM SYMBOL) TUESDAY 11AM-12:30PM <->",
        arrow = null, distanceFeet = distance, x = x, y = 1000.0,
    )

    @Test fun `a hydrant takes thirty feet off its own curb`() {
        val at = GeoPoint(40.69, -73.94)
        val (x, y) = NycCurb.statePlane(at)
        val rows = listOf(sign(20, x - 80), sign(180, x + 80)).map { it.copy(y = y) }
        fun hydrantFeet(dy: Double) =
            NycCurb.read(rows, "Test St", at, listOf(Hydrant(x, y + dy, at)))!!.stretches.sumOf { it.hydrantFeet }
        assertEquals(30, hydrantFeet(3.0))
        // Across the street.
        assertEquals(0, hydrantFeet(-34.0))
    }

    @Test fun `a parked vehicle follows the street line and sits at its curb`() {
        val at = GeoPoint(40.6900, -73.9400)
        // Runs a little north of due east, as Pulaski Street does, and is 34 ft curb to curb.
        val line = StreetLine(listOf(GeoPoint(40.68995, -73.9405), GeoPoint(40.69005, -73.9395)), 34.0)
        fun place(heading: Double, side: StreetSide?) = TrafficArrows.parkedPlace(at, heading, side, listOf(line))

        assertEquals(82.5, place(66.0, null)!!.heading, 1.0)
        assertEquals(place(66.0, null)!!.heading + 180, place(246.0, null)!!.heading, 0.001)
        assertEquals(at, place(66.0, null)!!.point)

        val north = place(66.0, StreetSide.NORTH)!!.point
        val south = place(66.0, StreetSide.SOUTH)!!.point
        // Half the width less half a car from the line, on either side of it.
        assertEquals(2 * (34 * 0.3048 / 2 - 1.2), Geo.distanceMeters(north, south), 0.1)
        assert(north.lat > at.lat && south.lat < at.lat)
        // A cross street is not taken for this one.
        assertNull(place(0.0, StreetSide.NORTH))
    }

    @Test fun `at a corner the street the point is on is taken, not the cross street`() {
        val corner = GeoPoint(40.6900, -73.9400)
        // An east-west street through the corner, and a north-south one about 11 m east of it.
        val eastWest = StreetLine(listOf(GeoPoint(40.6900, -73.9410), GeoPoint(40.6900, -73.9390)), 34.0)
        val northSouth = StreetLine(listOf(GeoPoint(40.6890, -73.93987), GeoPoint(40.6910, -73.93987)), 34.0)
        // A point 2 m north of the east-west street, with a heading estimate that points up the cross street.
        val at = StreetDirections.move(corner, 0.0, 2.0)
        val place = TrafficArrows.parkedPlace(at, 0.0, StreetSide.NORTH, listOf(northSouth, eastWest))!!
        // Lined up along the east-west street (due east or west), not the north-south one.
        assertEquals(90.0, place.heading % 180, 1.0)
    }

    @Test fun `a point already at the curb is drawn where it is`() {
        val centre = GeoPoint(40.6900, -73.9400)
        val line = StreetLine(listOf(GeoPoint(40.6900, -73.9410), GeoPoint(40.6900, -73.9390)), 60.0)
        // 6 m north of the middle of a street whose curb is about 8 m out.
        val at = StreetDirections.move(centre, 0.0, 6.0)
        val place = TrafficArrows.parkedPlace(at, 90.0, StreetSide.NORTH, listOf(line))!!
        assertEquals(0.0, Geo.distanceMeters(at, place.point), 0.2)
    }

    @Test fun `a shared spot gives the legal limit only when every sign was read`() {
        val zone = ZoneId.of("America/New_York")
        fun instant(text: String) = java.time.LocalDateTime.parse(text).atZone(zone).toInstant()
        val cleaning = WeeklyWindow(
            setOf(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.THURSDAY), LocalTime.of(12, 0), LocalTime.of(13, 30),
        )
        val start = instant("2026-12-14T06:57:00")
        val session = ParkingSession(
            segmentId = null, cityId = "nyc", address = "238 Pulaski St", location = GeoPoint(40.693264, -73.941613),
            accuracyMeters = null, side = StreetSide.NORTH, parkingZoneId = null, timeZoneId = zone.id,
            startedAt = start, expectedEndAt = start.plusSeconds(3600), endedAt = null, costCents = 0,
            cleaningWindows = listOf(cleaning), signsRead = true,
        )
        val message = ShareMessage.parked(session, start)
        assert(message.endsWith("Legal until Mon, Dec 14, 12:00 PM, when street cleaning starts")) { message }
        assert("Expected" !in message)

        val suspended = ShareMessage.parked(session, start, setOf(LocalDate.parse("2026-12-14")))
        assert(
            suspended.endsWith(
                "Legal until Thu, Dec 17, 12:00 PM, when street cleaning starts\n" +
                    "Street cleaning is suspended Mon, Dec 14",
            ),
        ) { suspended }

        // A time the driver chose is given as well as the limit.
        val leave = MoveByRules.leaveBy(MoveBy(instant("2026-12-14T12:00:00"), MoveReason.CLEANING), start)!!
        assertEquals(instant("2026-12-14T11:50:00"), leave)
        assertNull(MoveByRules.leaveBy(MoveBy(start.plusSeconds(300), MoveReason.CLEANING), start))
        val chosen = ShareMessage.parked(session.copy(expectedEndAt = leave, timeChosen = true), start)
        assert(
            chosen.endsWith(
                "Expected by Mon, Dec 14, 11:50 AM\n" +
                    "Legal until Mon, Dec 14, 12:00 PM, when street cleaning starts",
            ),
        ) { chosen }

        // A temporary sign takes over only when it is sooner than the posted rules.
        val sooner = session.copy(tempMoveBy = instant("2026-12-14T09:00:00"))
        val signed = ShareMessage.parked(sooner, start)
        assert(signed.endsWith("Must move by Mon, Dec 14, 9:00 AM (temporary sign I noted)")) { signed }
        val later = session.copy(tempMoveBy = instant("2026-12-15T09:00:00"))
        assertEquals(message, ShareMessage.parked(later, start))
        assertEquals(MoveReason.TEMPORARY, ReminderPlanner.cleaning(sooner, start, 60, emptySet())!!.reason)

        val unsure = ShareMessage.parked(session.copy(signsRead = false), start)
        assert(unsure.endsWith("Expected by Mon, Dec 14, 7:57 AM")) { unsure }
    }

    @Test fun `a pin is placed in front of or across from the nearest building`() {
        // An east-west street; the buildings on its south side are 8 m from the line.
        val street = listOf(GeoPoint(40.6900, -73.9450), GeoPoint(40.6900, -73.9350))
        fun at(lat: Double, lng: Double) = GeoPoint(lat, lng)
        val south = 40.68993
        val north = 40.69007
        val buildings = listOf(
            AddressPoint("236", "PULASKI ST", at(south, -73.94205)),
            AddressPoint("238", "PULASKI ST", at(south, -73.94190)),
            AddressPoint("240", "PULASKI ST", at(south, -73.94175)),
            AddressPoint("237", "PULASKI ST", at(north, -73.94190)),
            AddressPoint("12", "CLIFTON PL", at(north, -73.94600)),
        )
        fun say(lat: Double, lng: Double, side: StreetSide?) =
            NearAddress.describe(at(lat, lng), side, buildings, street)

        // On the same side as 237 and level with it.
        assertEquals("In front of 237 Pulaski St", say(40.69004, -73.94190, StreetSide.NORTH))
        // On the south curb, level with 238, even with the pin sitting in the road.
        assertEquals("In front of 238 Pulaski St", say(40.69000, -73.94190, StreetSide.SOUTH))
        // The north side has no building level with this pin, so it is across from one on the south.
        assertEquals("Across from 240 Pulaski St", say(40.69004, -73.94172, StreetSide.NORTH))
        // Too far along the street from any building to be in front of or across from it.
        assertEquals("Near 240 Pulaski St", say(40.69004, -73.9413, StreetSide.NORTH))
        // Without a chosen side, a pin on the line cannot be placed on one side.
        assertEquals("Near 238 Pulaski St", say(40.69000, -73.94190, null))
        assertEquals("In front of 238 Pulaski St", say(40.68995, -73.94190, null))
        assertNull(NearAddress.describe(at(40.7, -73.9), null, buildings, street))
        assertEquals("Near 238 Pulaski St", NearAddress.describe(at(40.69000, -73.94190), null, buildings.take(3), null))
        assertEquals("Across from 238 Pulaski St, Brooklyn, NY 11206, USA",
            NearAddress.withPlace("Across from 238 Pulaski St", "240 Pulaski St, Brooklyn, NY 11206, USA"))
        assertEquals("Across from 238 Pulaski St", NearAddress.withPlace("Across from 238 Pulaski St", null))
        assertEquals("1st Ave", NearAddress.tidy("1ST AVE"))
    }

    @Test fun `saved signs come back and can cover a neighbouring square`() {
        val folder = File.createTempFile("signs", "").also { it.delete() }
        try {
            val store = SignStore(folder)
            val saved = CurbDownload(
                listOf(sign(20, 5.5).copy(arrow = "E")),
                listOf(Hydrant(1.0, 2.0, GeoPoint(40.0, -73.0))),
                at(14, 8),
            )
            store.save(1000, 2000, saved)
            val week = Duration.ofDays(7)
            assertEquals(saved, store.load(1000, 2000, at(15, 8), week))
            assertNull(store.load(1250, 2000, at(15, 8), week))
            assertEquals(saved, store.load(1250, 2000, at(15, 8), week, withinFeet = 500))
            assertNull(store.load(1000, 2000, at(30, 8), week))
        } finally {
            folder.deleteRecursively()
        }
    }
}

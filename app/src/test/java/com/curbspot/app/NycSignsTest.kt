package com.curbspot.app

import com.curbspot.app.domain.logic.AvailabilityEstimator
import com.curbspot.app.domain.logic.NycCurb
import com.curbspot.app.domain.logic.NycSignText
import com.curbspot.app.domain.logic.SignMeaning
import com.curbspot.app.domain.logic.SignRow
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.SideCapacity
import com.curbspot.app.domain.model.StreetSegment
import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.model.WeeklyWindow
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sign wording and the West 73rd Street rows are copied from the NYC data, December 2026. */
class NycSignsTest {

    private fun window(days: Set<java.time.DayOfWeek>, start: String, end: String) =
        WeeklyWindow(days, LocalTime.parse(start), LocalTime.parse(end))

    private val weekdays = setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY)

    @Test
    fun `street cleaning`() {
        assertEquals(
            SignMeaning.Cleaning(listOf(window(setOf(TUESDAY, FRIDAY), "11:00", "12:30"))),
            NycSignText.read("NO PARKING (SANITATION BROOM SYMBOL) TUESDAY FRIDAY 11AM-12:30PM <-> (SUPERSEDES SP-360C)"),
        )
    }

    @Test
    fun `bans with and without times`() {
        assertEquals(
            SignMeaning.Ban("No standing", emptyList()),
            NycSignText.read("NO STANDING ANYTIME --> (SUPERSEDES SP-1044BA; SP-10BA; SP-216BA & SP-270BA)"),
        )
        assertEquals(
            SignMeaning.Ban("No standing", listOf(window(weekdays, "08:00", "18:00"))),
            NycSignText.read("NO STANDING SCHOOL DAYS 8AM-6PM --> (SUPERSEDES SP-276CA & SP-925BA)"),
        )
        assertEquals(
            SignMeaning.Ban("No standing", listOf(window(weekdays + SATURDAY, "07:00", "16:00"))),
            NycSignText.read("NO STANDING 7AM-4PM EXCEPT SUNDAY <-> (SUPERSEDES SP-247B)"),
        )
        assertEquals(
            SignMeaning.Ban(
                "No parking",
                listOf(
                    window(setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY), "08:00", "18:00"),
                    window(setOf(FRIDAY), "08:00", "13:00"),
                ),
            ),
            NycSignText.read("NO PARKING MONDAY-THURSDAY 8AM-6PM FRIDAY 8AM-1PM -->"),
        )
        assertEquals(
            SignMeaning.Ban("No parking", listOf(window(weekdays + SATURDAY, "12:00", "20:00"))),
            NycSignText.read("NO PARKING NOON-8PM EXCEPT SUNDAY -->"),
        )
        assertEquals(
            SignMeaning.Ban("Reserved for other vehicles", listOf(window(weekdays, "08:00", "18:00"))),
            NycSignText.read("NLZ (SYMBOL) LOADING ONLY MONDAY-FRIDAY 8AM-6PM -->"),
        )
    }

    @Test
    fun `meters, notices and what cannot be read`() {
        assertEquals(
            SignMeaning.Meter(2, listOf(window(weekdays + SATURDAY, "09:00", "19:00"))),
            NycSignText.read("2 HMP 9AM-7PM EXCEPT SUNDAY --> (SUPERSEDES R7-182RBA)"),
        )
        assertTrue(NycSignText.read("1 HMP COMMERCIAL VEHICLES ONLY 7AM-7PM EXCEPT SUNDAY <->") is SignMeaning.Ban)
        assertEquals(SignMeaning.Ignored, NycSignText.read("PAY-BY-CELL LOCATOR NUMBER"))
        assertEquals(
            SignMeaning.Unclear,
            NycSignText.read("NO PARKING MAY 15-SEP 15 SATURDAY SUNDAY & HOLIDAYS <-> (SUPERSEDES PS-111G)"),
        )
        assertEquals("NO PARKING ANYTIME", NycSignText.display("NO PARKING ANYTIME <-> (SUPERSEDES SP-854C)"))
        assertTrue(SUNDAY !in weekdays)
    }

    @Test
    fun `time limits, short day names and taxi stands`() {
        assertEquals(
            SignMeaning.Meter(2, listOf(window(weekdays + SATURDAY, "08:00", "19:00"))),
            NycSignText.read("2 HOUR PARKING 8AM-7PM EXCEPT SUNDAY <-> (SUPERSEDES R7-128R)"),
        )
        assertEquals(
            SignMeaning.Ban("No standing", listOf(window(weekdays, "07:00", "19:00"))),
            NycSignText.read("NO STANDING 7AM-7PM MON THRU FRI EXCEPT AUTHORIZED VEHICLES <------>"),
        )
        assertTrue(NycSignText.read("TAXI (SYMBOL) TAXI RELIEF STAND 1 HOUR LIMIT -->") is SignMeaning.Ban)
    }

    private val meterOff = "METERS ARE NOT IN EFFECT ABOVE TIMES"
    private val tueFri = "NO PARKING (SANITATION BROOM SYMBOL) TUESDAY FRIDAY 11AM-12:30PM"
    private val monThu = "NO PARKING (SANITATION BROOM SYMBOL) MONDAY THURSDAY 11AM-12:30PM"
    private val meter = "2 HMP 9AM-7PM EXCEPT SUNDAY"

    private fun row(side: String, feet: Int, text: String, arrow: String?, x: Int, y: Int) = SignRow(
        "WEST   73 STREET", "BROADWAY", "WEST END AVENUE", side, text, arrow, feet, x.toDouble(), y.toDouble(),
    )

    /** Broadway is to the east, so "East" points back toward the corner distances start from. */
    private val rows = listOf(
        row("S", 115, "$tueFri -->", "East", 989155, 223355),
        row("S", 115, "$meter -->", "East", 989155, 223355),
        row("S", 115, meterOff, null, 989155, 223355),
        row("S", 162, "NO PARKING ANYTIME --> (SUPERSEDES SP-854CA)", "East", 989113, 223377),
        row("S", 290, "$tueFri <->", null, 989002, 223439),
        row("S", 386, "$tueFri <->", null, 988918, 223486),
        row("S", 482, "$tueFri <->", null, 988834, 223532),
        row("S", 608, "$tueFri <->", null, 988723, 223593),
        row("N", 124, "$monThu -->", "East", 988687, 223630),
        row("N", 186, "NO STANDING ANYTIME -->", "East", 988687, 223630),
        row("N", 235, "$monThu -->", "East", 989056, 223443),
        row("N", 283, "NO STANDING ANYTIME -->", "East", 988687, 223630),
        row("N", 283, "$monThu -->", "West", 988687, 223630),
        row("N", 597, "$monThu <->", null, 988687, 223630),
    )

    private val curbPoint = GeoPoint(40.78002, -73.98235)
    private val zone = ZoneId.of("America/New_York")

    @Test
    fun `the projection agrees with the positions in the data`() {
        // Between Columbus and Amsterdam on West 73rd Street.
        val (x, y) = NycCurb.statePlane(GeoPoint(40.7790, -73.9790))
        assertEquals(990_060.0, x, 400.0)
        assertEquals(223_100.0, y, 400.0)
    }

    @Test
    fun `street names match across spellings`() {
        assertEquals(NycCurb.streetKey("WEST   73 STREET"), NycCurb.streetKey("W 73rd St"))
        assertEquals("CENTRAL PARK WEST", NycCurb.streetKey("Central Park W"))
        assertEquals("ST MARKS PLACE", NycCurb.streetKey("St Marks Pl"))
    }

    @Test
    fun `signs become stretches of curb`() {
        val curb = NycCurb.read(rows, "West 73rd Street", curbPoint)!!
        val south = curb.stretches.filter { it.side == StreetSide.SOUTH }
        assertEquals(listOf(115, 47, 128, 96, 96, 126, 20), south.map { it.feet })
        assertEquals(2, south[0].meterHours)
        assertTrue(south[0].cleaning.isNotEmpty())
        // The "no parking anytime" arrow points from its post back toward Broadway.
        assertEquals("No parking", south[1].bans.single().description)
        assertTrue(south.drop(2).all { it.bans.isEmpty() && it.cleaning.isNotEmpty() })
        assertTrue(curb.signs.any { it.text == "NO PARKING ANYTIME" })
    }

    @Test
    fun `a block elsewhere or another street is not matched`() {
        assertNull(NycCurb.read(rows, "West 74th Street", curbPoint))
        assertNull(NycCurb.read(rows, "West 73rd Street", GeoPoint(40.7700, -73.9700)))
        assertNotNull(NycCurb.read(rows, "W 73rd St", curbPoint))
        // The data spells some names with a space the phone leaves out.
        val spaced = rows.map { it.copy(onStreet = "DE KALB AVENUE") }
        assertNotNull(NycCurb.read(spaced, "Dekalb Ave", curbPoint))
    }

    private fun segment(): StreetSegment {
        val curb = NycCurb.read(rows, "West 73rd Street", curbPoint)!!
        return StreetSegment(
            id = "x", cityId = "nyc", streetName = "West 73rd Street", blockLabel = "test", location = curbPoint,
            sides = listOf(SideCapacity(StreetSide.NORTH, 31), SideCapacity(StreetSide.SOUTH, 31)),
            alternateSide = emptyList(), restrictions = emptyList(), construction = emptyList(),
            signs = curb.signs, schoolParking = emptyList(), speedLimitMph = 25, speedBumps = 0,
            publicParking = null, curb = curb.stretches,
        )
    }

    @Test
    fun `only curb that is legal now is counted`() {
        val empty = mapOf(StreetSide.NORTH to 0.0, StreetSide.SOUTH to 0.0)
        fun southAt(time: String) = AvailabilityEstimator
            .estimate(segment(), empty, Instant.parse(time), zone)
            .sides.first { it.side == StreetSide.SOUTH }
        // Monday noon: all but the 47 ft no-parking stretch, in runs of 115 and 466 ft.
        assertEquals(5 + 23, southAt("2026-12-14T17:00:00Z").spaces)
        // Tuesday during cleaning.
        val cleaning = southAt("2026-12-15T16:30:00Z")
        assertEquals(0, cleaning.spaces)
        assertEquals("Street cleaning now", cleaning.blockedReason)
    }
}

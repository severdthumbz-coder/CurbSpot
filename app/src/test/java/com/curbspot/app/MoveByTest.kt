package com.curbspot.app

import com.curbspot.app.data.repository.CurbDownload
import com.curbspot.app.data.repository.SignStore
import com.curbspot.app.domain.logic.CurbTerms
import com.curbspot.app.domain.logic.Hydrant
import com.curbspot.app.domain.logic.MoveByRules
import com.curbspot.app.domain.logic.MoveReason
import com.curbspot.app.domain.logic.NycCurb
import com.curbspot.app.domain.logic.SignRow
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

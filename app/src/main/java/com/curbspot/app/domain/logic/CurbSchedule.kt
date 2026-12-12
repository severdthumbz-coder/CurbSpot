package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.AlternateSideRule
import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.model.WeeklyWindow
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class Occurrence(val start: Instant, val end: Instant)

/** Pure calendar math for recurring curb rules. java.time resolves DST gaps and overlaps. */
object CurbSchedule {

    private const val SEARCH_DAYS = 21L

    private fun occurrenceOn(window: WeeklyWindow, date: LocalDate, zone: ZoneId): Occurrence {
        val endDate = if (window.end > window.start) date else date.plusDays(1)
        return Occurrence(
            start = date.atTime(window.start).atZone(zone).toInstant(),
            end = endDate.atTime(window.end).atZone(zone).toInstant(),
        )
    }

    private fun occurrences(
        windows: List<WeeklyWindow>,
        around: Instant,
        zone: ZoneId,
        suspended: Set<LocalDate>,
    ): Sequence<Occurrence> {
        // Start at yesterday so an overnight window that is still running is found.
        val first = around.atZone(zone).toLocalDate().minusDays(1)
        return (0L..SEARCH_DAYS).asSequence()
            .map { first.plusDays(it) }
            .filter { it !in suspended }
            .flatMap { date ->
                windows.filter { date.dayOfWeek in it.days }
                    .map { occurrenceOn(it, date, zone) }
                    .sortedBy { it.start }
                    .asSequence()
            }
    }

    fun activeAt(
        windows: List<WeeklyWindow>,
        at: Instant,
        zone: ZoneId,
        suspended: Set<LocalDate> = emptySet(),
    ): Occurrence? = occurrences(windows, at, zone, suspended)
        .firstOrNull { at >= it.start && at < it.end }

    /** First occurrence that starts strictly after [after]. */
    fun nextStartingAfter(
        windows: List<WeeklyWindow>,
        after: Instant,
        zone: ZoneId,
        suspended: Set<LocalDate> = emptySet(),
    ): Occurrence? = occurrences(windows, after, zone, suspended).firstOrNull { it.start > after }

    /**
     * The side that can stay parked the longest from [at]: not being cleaned now and with the most
     * distant next cleaning. Null when the street has no alternate-side rule.
     */
    fun recommendedSide(
        sides: List<StreetSide>,
        rules: List<AlternateSideRule>,
        at: Instant,
        zone: ZoneId,
        suspended: Set<LocalDate> = emptySet(),
    ): StreetSide? {
        if (rules.isEmpty()) return null
        return sides
            .filter { side -> activeAt(windowsFor(rules, side), at, zone, suspended) == null }
            .maxByOrNull { side ->
                nextStartingAfter(windowsFor(rules, side), at, zone, suspended)
                    ?.start?.epochSecond ?: Long.MAX_VALUE
            }
    }

    fun windowsFor(rules: List<AlternateSideRule>, side: StreetSide?): List<WeeklyWindow> =
        rules.filter { side == null || it.side == side }.map { it.window }

    fun describe(window: WeeklyWindow): String {
        val days = DayOfWeek.entries.filter { it in window.days }
            .joinToString(", ") { it.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }
        return "$days ${clock(window.start)} to ${clock(window.end)}"
    }

    private fun clock(time: LocalTime): String {
        val hour = if (time.hour % 12 == 0) 12 else time.hour % 12
        val suffix = if (time.hour < 12) "AM" else "PM"
        return "$hour:${time.minute.toString().padStart(2, '0')} $suffix"
    }

    /** Compact storage format, e.g. "MONDAY,THURSDAY|08:30|10:00;TUESDAY|11:30|13:00". */
    fun encode(windows: List<WeeklyWindow>): String = windows.joinToString(";") { w ->
        "${w.days.sorted().joinToString(",") { it.name }}|${w.start}|${w.end}"
    }

    fun decode(text: String): List<WeeklyWindow> = text.split(';').filter { it.isNotBlank() }.map { part ->
        val (days, start, end) = part.split('|')
        WeeklyWindow(
            days = days.split(',').map(DayOfWeek::valueOf).toSet(),
            start = LocalTime.parse(start),
            end = LocalTime.parse(end),
        )
    }
}

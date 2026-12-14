package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.WeeklyWindow
import java.time.DayOfWeek
import java.time.LocalTime

/** What one New York parking sign asks of a driver of a private car. */
sealed interface SignMeaning {
    /** Says nothing about whether a car may park, such as a bus route panel. */
    data object Ignored : SignMeaning

    /** Alternate-side street cleaning. */
    data class Cleaning(val windows: List<WeeklyWindow>) : SignMeaning

    /** A car may not park here. No [windows] means at any time. */
    data class Ban(val description: String, val windows: List<WeeklyWindow>) : SignMeaning

    /** Parking for at most [hours] during [windows], at a meter or free. */
    data class Meter(val hours: Int?, val windows: List<WeeklyWindow>) : SignMeaning

    /** About parking, but not in a form this app can read. The driver must read the sign. */
    data object Unclear : SignMeaning
}

/** Reads the wording of the sign descriptions in the NYC DOT sign data. */
object NycSignText {

    fun read(description: String): SignMeaning {
        val raw = description.uppercase()
        if (raw.isBlank() || IGNORED.any { it in raw }) return SignMeaning.Ignored
        val text = clean(raw)
        val cleaning = "BROOM" in raw
        val banned = cleaning || listOf("NO PARKING", "NO STANDING", "NO STOPPING", "BUS STOP").any { it in text }
        val metered = "HMP" in text || "METERED PARKING" in text
        val reserved = "ONLY" in text
        val limited = "HOUR PARKING" in text
        // Stands set aside for taxis, worded as a permission rather than a ban.
        if (!banned && "TAXI" in text && "STAND" in text) return SignMeaning.Ban("Taxi stand", emptyList())
        if (!banned && !metered && !reserved && !limited) {
            return if ("PARK" in text || "STAND" in text) SignMeaning.Unclear else SignMeaning.Ignored
        }
        // Seasonal rules depend on the date, which a weekly window cannot say.
        if (MONTH.containsMatchIn(text)) return SignMeaning.Unclear
        val windows = windows(text) ?: return SignMeaning.Unclear
        return when {
            cleaning -> if (windows.isEmpty()) SignMeaning.Unclear else SignMeaning.Cleaning(windows)
            metered && "COMMERCIAL" in text -> SignMeaning.Ban("Commercial vehicles only", windows)
            metered && !banned -> SignMeaning.Meter(HOURS.find(text)?.groupValues?.get(1)?.toIntOrNull(), windows)
            "BUS STOP" in text -> SignMeaning.Ban("Bus stop", windows)
            "NO STOPPING" in text -> SignMeaning.Ban("No stopping", windows)
            "NO STANDING" in text -> SignMeaning.Ban("No standing", windows)
            "NO PARKING" in text -> SignMeaning.Ban("No parking", windows)
            reserved -> SignMeaning.Ban("Reserved for other vehicles", windows)
            else -> SignMeaning.Meter(HOURS.find(text)?.groupValues?.get(1)?.toIntOrNull(), windows)
        }
    }

    /** The wording without the notes and arrows, for showing to the driver. */
    fun display(description: String): String = clean(description.uppercase())

    private fun clean(raw: String): String = raw
        .replace(Regex("\\([^)]*\\)"), " ")
        .replace(Regex("<-+>|-+>|<-+"), " ")
        .replace(Regex("W/ ?SINGLE ARROW|SINGLE ARROW"), " ")
        .replace(Regex("\\b(MON|TUES?|WED|THURS?|FRI|SAT|SUN)\\b")) { fullDay(it.value) }
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun fullDay(short: String): String = DayOfWeek.entries.first { it.name.startsWith(short.take(3)) }.name

    /**
     * The weekly windows in [text]: empty when it names no day or time, meaning at all times, and
     * null when it has numbers that cannot be made into a window.
     */
    private fun windows(text: String): List<WeeklyWindow>? {
        val ranges = TIME_RANGE.findAll(text).toList()
        if (ranges.isEmpty()) {
            if (LOOSE_TIME.containsMatchIn(text)) return null
            val days = days(text) ?: return emptyList()
            return listOf(WeeklyWindow(days, LocalTime.MIDNIGHT, LocalTime.MIDNIGHT))
        }
        // Days can lead each time ("MONDAY 8AM-6PM FRIDAY 8AM-1PM") or follow them all.
        val trailing = days(text.substring(ranges.last().range.last + 1))
        var from = 0
        var previous: Set<DayOfWeek>? = null
        return ranges.map { match ->
            val leading = days(text.substring(from, match.range.first))
            from = match.range.last + 1
            val days = leading ?: trailing ?: previous ?: EVERY_DAY
            previous = leading ?: previous
            val start = time(match.groupValues[1]) ?: return null
            val end = time(match.groupValues[2]) ?: return null
            WeeklyWindow(days, start, end)
        }
    }

    /** Null when no day is named. */
    private fun days(part: String): Set<DayOfWeek>? {
        if ("SCHOOL DAYS" in part) return WEEKDAYS
        if ("ALL DAYS" in part) return EVERY_DAY
        DAY_RANGE.find(part)?.let { match ->
            val first = DayOfWeek.valueOf(match.groupValues[1])
            val last = DayOfWeek.valueOf(match.groupValues[2])
            return DayOfWeek.entries.filter { it >= first && it <= last }.toSet()
        }
        val named = DayOfWeek.entries.filter { it.name in part }.toSet()
        if (named.isEmpty()) return null
        return when {
            "INCLUDING" in part -> EVERY_DAY
            "EXCEPT" in part -> EVERY_DAY - named
            else -> named
        }
    }

    private fun time(word: String): LocalTime? {
        if (word == "NOON") return LocalTime.NOON
        if (word == "MIDNIGHT") return LocalTime.MIDNIGHT
        val match = CLOCK.matchEntire(word) ?: return null
        val hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].ifEmpty { "0" }.toInt()
        if (hour !in 1..12 || minute !in 0..59) return null
        return LocalTime.of(hour % 12 + if (match.groupValues[3] == "PM") 12 else 0, minute)
    }

    private val IGNORED = listOf(
        "PANEL", "LOCATOR", "METERS ARE NOT IN EFFECT", "NO DESCRIPTION",
    )
    private const val TIME = "(?:\\d{1,2}(?::\\d{2})? ?[AP]M|NOON|MIDNIGHT)"
    private val TIME_RANGE = Regex("($TIME) ?(?:-|TO) ?($TIME)")
    private val LOOSE_TIME = Regex("\\d ?[AP]M|NOON|MIDNIGHT")
    private val CLOCK = Regex("(\\d{1,2})(?::(\\d{2}))? ?([AP]M)")
    private val HOURS = Regex("(\\d+) ?(?:HMP|HOUR)")
    private val MONTH = Regex("\\b(JAN|FEB|MAR|APR|MAY|JUN|JUL|AUG|SEP|SEPT|OCT|NOV|DEC) ?\\d")
    private const val DAY = "(MONDAY|TUESDAY|WEDNESDAY|THURSDAY|FRIDAY|SATURDAY|SUNDAY)"
    private val DAY_RANGE = Regex("$DAY ?(?:-|THRU|THROUGH) ?$DAY")
    private val EVERY_DAY = DayOfWeek.entries.toSet()
    private val WEEKDAYS = EVERY_DAY - DayOfWeek.SATURDAY - DayOfWeek.SUNDAY
}

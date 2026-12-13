package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.ParkingSession
import java.time.Duration
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

enum class HistoryRange(val label: String) { ALL("All time"), LAST_30_DAYS("30 days"), THIS_YEAR("This year") }

enum class HistorySort(val label: String) { NEWEST("Newest"), OLDEST("Oldest"), LOCATION("Location A-Z") }

data class HistoryFilter(
    val query: String = "",
    val cityId: String? = null,
    val range: HistoryRange = HistoryRange.ALL,
    val sort: HistorySort = HistorySort.NEWEST,
)

data class SpendPoint(val at: Instant, val totalCents: Long)

data class SpendSummary(
    val totalCents: Long,
    val thisMonthCents: Long,
    val cumulative: List<SpendPoint>,
)

object HistoryQuery {

    fun apply(
        sessions: List<ParkingSession>,
        filter: HistoryFilter,
        now: Instant,
        zone: ZoneId,
    ): List<ParkingSession> {
        val needle = filter.query.trim()
        val year = now.atZone(zone).year
        val matching = sessions.filter { s ->
            !s.isActive &&
                (filter.cityId == null || s.cityId == filter.cityId) &&
                (needle.isEmpty() ||
                    s.address.contains(needle, ignoreCase = true) ||
                    s.note.contains(needle, ignoreCase = true) ||
                    s.parkingZoneId?.contains(needle, ignoreCase = true) == true) &&
                when (filter.range) {
                    HistoryRange.ALL -> true
                    HistoryRange.LAST_30_DAYS -> s.startedAt >= now.minus(Duration.ofDays(30))
                    HistoryRange.THIS_YEAR -> s.startedAt.atZone(zone).year == year
                }
        }
        return when (filter.sort) {
            HistorySort.NEWEST -> matching.sortedByDescending { it.startedAt }
            HistorySort.OLDEST -> matching.sortedBy { it.startedAt }
            HistorySort.LOCATION -> matching.sortedWith(
                compareBy<ParkingSession> { it.address.lowercase() }.thenByDescending { it.startedAt },
            )
        }
    }

    /** Lifetime spend, including what has been logged on the active session. */
    fun spend(sessions: List<ParkingSession>, now: Instant, zone: ZoneId): SpendSummary {
        val month = YearMonth.from(now.atZone(zone))
        var running = 0L
        val cumulative = sessions.sortedBy { it.startedAt }.map {
            running += it.costCents
            SpendPoint(it.startedAt, running)
        }
        return SpendSummary(
            totalCents = running,
            thisMonthCents = sessions
                .filter { YearMonth.from(it.startedAt.atZone(zone)) == month }
                .sumOf { it.costCents },
            cumulative = cumulative,
        )
    }
}

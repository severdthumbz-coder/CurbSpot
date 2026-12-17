package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.CurbStretch
import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.model.TimeLimit
import com.curbspot.app.domain.model.WeeklyWindow
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

enum class MoveReason(val label: String) {
    CLEANING("street cleaning"),
    BAN("a no-parking time"),
    TIME_LIMIT("the time limit"),
    TEMPORARY("a temporary sign"),
}

/** When the car has to be gone, and why. A time in the past means the rule is already in effect. */
data class MoveBy(val at: Instant, val reason: MoveReason)

/** The posted rules that end a stay on one side of a block. */
data class CurbTerms(
    val cleaning: List<WeeklyWindow>,
    val bans: List<WeeklyWindow> = emptyList(),
    val limits: List<TimeLimit> = emptyList(),
    /** From a temporary sign the driver noted; like any other rule it can only end a stay sooner. */
    val temporary: Instant? = null,
)

/**
 * When a parked car next has to move. The car's place along the block is not known closely enough
 * to pick one stretch of curb, so every rule on its side counts, which can only make this earlier
 * than it needs to be.
 */
/** How loudly a move-by message should speak: calm, soon, or now. */
enum class Urgency { INFO, SOON, NOW }

object MoveByRules {

    /** Within this long of the limit, the message turns from calm to a warning. */
    val SOON_WITHIN: Duration = Duration.ofHours(1)

    /** Red only once the limit has arrived; a limit hours away is information, not an alarm. */
    fun urgency(at: Instant, now: Instant): Urgency = when {
        at <= now -> Urgency.NOW
        Duration.between(now, at) <= SOON_WITHIN -> Urgency.SOON
        else -> Urgency.INFO
    }

    /** How far ahead of the legal limit a driver is offered to leave. */
    val LEAVE_EARLY: Duration = Duration.ofMinutes(10)

    /** The time to aim to leave by, or null when [move] is too close for that to be any use. */
    fun leaveBy(move: MoveBy?, now: Instant): Instant? = move?.at?.minus(LEAVE_EARLY)?.takeIf { it > now }

    /**
     * Null when the answer would be a guess: no sign data for this side, a sign on it that could
     * not be read, or no curb on it where parking is ever allowed.
     */
    fun terms(curb: List<CurbStretch>, side: StreetSide?): CurbTerms? {
        val onSide = curb.filter { it.side == side }
        if (onSide.isEmpty() || onSide.any { it.unclear }) return null
        val parkable = onSide.filter { stretch -> stretch.bans.none { it.window == null } }
        if (parkable.isEmpty()) return null
        return CurbTerms(
            cleaning = parkable.flatMap { it.cleaning }.distinct(),
            bans = parkable.flatMap { stretch -> stretch.bans.mapNotNull { it.window } }.distinct(),
            limits = parkable.flatMap { it.limits }.distinct(),
        )
    }

    /**
     * The first reason to move as seen at [at], for a car parked since [parkedAt]. Events starting
     * no later than [after] are passed over. Only street cleaning is affected by [suspended] days.
     */
    fun next(
        terms: CurbTerms,
        parkedAt: Instant,
        at: Instant,
        zone: ZoneId,
        suspended: Set<LocalDate> = emptySet(),
        after: Instant? = null,
    ): MoveBy? {
        fun window(windows: List<WeeklyWindow>, skipped: Set<LocalDate>): Instant? {
            val running = CurbSchedule.activeAt(windows, at, zone, skipped)
            if (running != null && (after == null || running.start > after)) return running.start
            val from = if (after != null && after > at) after else at
            return CurbSchedule.nextStartingAfter(windows, from, zone, skipped)?.start
        }
        val found = buildList {
            window(terms.cleaning, suspended)?.let { add(MoveBy(it, MoveReason.CLEANING)) }
            window(terms.bans, emptySet())?.let { add(MoveBy(it, MoveReason.BAN)) }
            terms.temporary?.let { if (after == null || it > after) add(MoveBy(it, MoveReason.TEMPORARY)) }
            terms.limits.forEach { limit ->
                val deadline = deadline(limit, parkedAt, zone) ?: return@forEach
                if (after == null || deadline > after) add(MoveBy(deadline, MoveReason.TIME_LIMIT))
            }
        }
        return found.minByOrNull { it.at }
    }

    /** When a car parked at [parkedAt] has used up [limit]; null if it never does. */
    private fun deadline(limit: TimeLimit, parkedAt: Instant, zone: ZoneId): Instant? {
        val allowed = Duration.ofHours(limit.hours.toLong())
        val windows = listOf(limit.window)
        var period = CurbSchedule.activeAt(windows, parkedAt, zone)
            ?: CurbSchedule.nextStartingAfter(windows, parkedAt, zone)
        repeat(PERIODS_TO_TRY) {
            val current = period ?: return null
            var end = current.end
            var start = current.start
            // Periods that run into each other, as round-the-clock rules do, count as one.
            var joined = 0
            while (joined < PERIODS_TO_TRY) {
                val following = CurbSchedule.nextStartingAfter(windows, start, zone) ?: break
                if (following.start > end) break
                start = following.start
                end = maxOf(end, following.end)
                joined++
            }
            val deadline = maxOf(parkedAt, current.start).plus(allowed)
            if (deadline < end) return deadline
            period = CurbSchedule.nextStartingAfter(windows, end, zone)
        }
        return null
    }

    private const val PERIODS_TO_TRY = 14

    fun encode(bans: List<WeeklyWindow>, limits: List<TimeLimit>): String =
        CurbSchedule.encode(bans) + "#" +
            limits.joinToString("/") { "${it.hours}@${CurbSchedule.encode(listOf(it.window))}" }

    fun decode(text: String): Pair<List<WeeklyWindow>, List<TimeLimit>> {
        val bans = text.substringBefore('#')
        val limits = text.substringAfter('#', "").split('/').filter { it.isNotBlank() }.mapNotNull { part ->
            val window = CurbSchedule.decode(part.substringAfter('@')).firstOrNull() ?: return@mapNotNull null
            TimeLimit(part.substringBefore('@').toInt(), window)
        }
        return CurbSchedule.decode(bans) to limits
    }

    /** A rule that names no hours applies round the clock. */
    fun allDay(days: Set<java.time.DayOfWeek>) = WeeklyWindow(days, LocalTime.MIDNIGHT, LocalTime.MIDNIGHT)
}

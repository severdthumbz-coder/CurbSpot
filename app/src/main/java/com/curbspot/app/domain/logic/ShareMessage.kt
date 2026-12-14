package com.curbspot.app.domain.logic

import java.time.LocalDate
import java.time.Instant
import java.time.Duration
import com.curbspot.app.domain.model.ParkingSession
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The words sent to another person about where the car is. */
object ShareMessage {
    private val time = DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a", Locale.US)
    private val day = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
    private val LOOK_AHEAD = Duration.ofDays(7)

    /**
     * Times are given in the city's local time, whatever the phone is set to. Where every posted
     * sign on the side was read, the legal limit is given, counting [suspended] street cleaning
     * days as of [now]; the driver's own time is added only if they chose one.
     */
    fun parked(session: ParkingSession, now: Instant = session.startedAt, suspended: Set<LocalDate> = emptySet()): String {
        val zone = ZoneId.of(session.timeZoneId)
        val lead = if (session.isActive) "My car is parked at" else "I parked at"
        val side = session.side?.let { " (${it.label.lowercase()})" }.orEmpty()
        val point = String.format(Locale.US, "%.6f,%.6f", session.location.lat, session.location.lng)
        return buildList {
            add("$lead ${session.address}$side")
            add("https://www.google.com/maps/search/?api=1&query=$point")
            add("Parked ${session.startedAt.atZone(zone).format(time)}")
            if (session.isActive) addAll(until(session, now, suspended, zone))
            if (session.note.isNotBlank()) add("Note: ${session.note.trim()}")
        }.joinToString("\n")
    }

    private fun until(session: ParkingSession, now: Instant, suspended: Set<LocalDate>, zone: ZoneId): List<String> {
        fun at(instant: Instant) = instant.atZone(zone).format(time)
        val expected = listOf("Expected by ${at(session.expectedEndAt)}")
        if (!session.signsRead) {
            val sign = session.tempMoveBy ?: return expected
            return expected + temporary(sign <= now, at(sign))
        }
        val move = MoveByRules.next(ReminderPlanner.termsOf(session), session.startedAt, now, zone, suspended)
        if (move == null) return expected + suspensions(session, now, null, suspended, zone)
        val own = if (session.timeChosen) expected else emptyList()
        val limit = when {
            move.reason == MoveReason.TEMPORARY -> listOf(temporary(move.at <= now, at(move.at)))
            move.at <= now && move.reason == MoveReason.TIME_LIMIT ->
                listOf("The posted time limit ran out ${at(move.at)}")
            move.at <= now -> listOf("No parking on this side now: ${move.reason.label}")
            move.reason == MoveReason.TIME_LIMIT ->
                listOf("Legal until ${at(move.at)}, when the posted time limit runs out")
            else -> listOf("Legal until ${at(move.at)}, when ${move.reason.label} starts")
        }
        return own + limit + suspensions(session, now, move.at, suspended, zone)
    }

    private fun temporary(passed: Boolean, time: String) =
        if (passed) "A temporary sign has applied since $time" else "Must move by $time (temporary sign I noted)"

    private fun suspensions(
        session: ParkingSession,
        now: Instant,
        end: Instant?,
        suspended: Set<LocalDate>,
        zone: ZoneId,
    ): List<String> {
        val skipped = skippedCleaning(session, now, end ?: now.plus(LOOK_AHEAD), suspended, zone)
        if (skipped.isEmpty()) return emptyList()
        return listOf("Street cleaning is suspended ${skipped.joinToString(" and ") { it.format(day) }}")
    }

    /** Days up to [end] on which cleaning would have run but is suspended. */
    private fun skippedCleaning(
        session: ParkingSession,
        now: Instant,
        end: Instant,
        suspended: Set<LocalDate>,
        zone: ZoneId,
    ): List<LocalDate> {
        val windows = session.cleaningWindows
        val starts = generateSequence(
            CurbSchedule.activeAt(windows, now, zone) ?: CurbSchedule.nextStartingAfter(windows, now, zone),
        ) { CurbSchedule.nextStartingAfter(windows, it.start, zone) }
        return starts.map { it.start }
            .takeWhile { it < end }
            .map { it.atZone(zone).toLocalDate() }
            .filter { it in suspended }
            .distinct()
            .take(3)
            .toList()
    }
}

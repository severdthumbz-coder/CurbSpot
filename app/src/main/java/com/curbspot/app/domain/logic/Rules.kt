package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.Favorite
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.ParkingSession
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object Geo {
    const val ONE_MILE_METERS = 1609.344

    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLng = Math.toRadians(b.lng - a.lng)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLng / 2).pow(2)
        return 2 * 6_371_000.0 * asin(sqrt(h.coerceAtMost(1.0)))
    }
}

/** Basic VIN format check only: 17 characters, no I, O or Q. The check digit is not verified. */
object Vin {
    const val LENGTH = 17

    fun normalize(input: String): String = input.filterNot { it.isWhitespace() || it == '-' }.uppercase()

    /** Returns a user-facing error, or null when [input] is well formed. */
    fun error(input: String): String? {
        val vin = normalize(input)
        return when {
            vin.any { it in "IOQ" } -> "A VIN never contains I, O or Q"
            vin.any { it !in 'A'..'Z' && it !in '0'..'9' } -> "Use letters and digits only"
            vin.length != LENGTH -> "A VIN has $LENGTH characters (you entered ${vin.length})"
            else -> null
        }
    }
}

object Money {
    private val pattern = Regex("""\d{0,6}([.,]\d{0,2})?""")

    /** Parses "12", "12.5" or "12,50" to cents. Blank is zero; anything else invalid is null. */
    fun parseCents(input: String): Long? {
        val text = input.trim().removePrefix("$")
        if (text.isEmpty()) return 0
        if (!pattern.matches(text) || text.none(Char::isDigit)) return null
        return BigDecimal(text.replace(',', '.')).movePointRight(2).toLong()
    }

    fun format(cents: Long): String = "$" + BigDecimal.valueOf(cents, 2).toPlainString()

    fun plain(cents: Long): String = if (cents == 0L) "" else BigDecimal.valueOf(cents, 2).toPlainString()
}

data class Reminder(val triggerAt: Instant, val eventAt: Instant)

object ReminderPlanner {

    /** Warning before the expected parking time runs out. Null once it was sent or the time has passed. */
    fun expiry(session: ParkingSession, now: Instant, leadMinutes: Int): Reminder? {
        if (!session.isActive || session.expiryNotified || session.expectedEndAt <= now) return null
        val ideal = session.expectedEndAt.minus(Duration.ofMinutes(leadMinutes.toLong()))
        return Reminder(maxOf(ideal, now), session.expectedEndAt)
    }

    /**
     * Warning before the next cleaning window on the parked side. If the window is already running,
     * or starts within the lead time, the warning is due immediately.
     */
    fun cleaning(
        session: ParkingSession,
        now: Instant,
        leadMinutes: Int,
        suspended: Set<LocalDate>,
    ): Reminder? {
        if (!session.isActive || session.cleaningWindows.isEmpty()) return null
        val zone = ZoneId.of(session.timeZoneId)
        val done = session.cleaningNotifiedFor
        val running = CurbSchedule.activeAt(session.cleaningWindows, now, zone, suspended)
        val next = if (running != null && (done == null || running.start > done)) {
            running
        } else {
            val after = if (done != null && done > now) done else now
            CurbSchedule.nextStartingAfter(session.cleaningWindows, after, zone, suspended) ?: return null
        }
        val ideal = next.start.minus(Duration.ofMinutes(leadMinutes.toLong()))
        return Reminder(maxOf(ideal, now), next.start)
    }
}

object NearbyAlertPolicy {
    private val COOLDOWN: Duration = Duration.ofHours(6)

    /** Suppresses repeats, and alerts for a spot the driver is already parked near. */
    fun shouldAlert(favorite: Favorite, active: ParkingSession?, now: Instant): Boolean {
        val last = favorite.lastAlertAt
        if (last != null && Duration.between(last, now) < COOLDOWN) return false
        return active == null ||
            Geo.distanceMeters(active.location, favorite.location) > Geo.ONE_MILE_METERS
    }
}

package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.AvailabilityEstimate
import com.curbspot.app.domain.model.SideAvailability
import com.curbspot.app.domain.model.StreetSegment
import com.curbspot.app.domain.model.StreetSide
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Turns occupancy (from sensors or a model) plus curb rules into a driver-facing estimate.
 *
 * The probability treats open spaces as Poisson-distributed: P(at least one) = 1 - e^(-expected).
 * It is a heuristic and has not been calibrated against observed data.
 */
object AvailabilityEstimator {

    private const val MAX_PROBABILITY = 0.97

    fun estimate(
        segment: StreetSegment,
        occupancyBySide: Map<StreetSide, Double>,
        at: Instant,
        zone: ZoneId,
        suspendedDates: Set<LocalDate> = emptySet(),
        isSimulated: Boolean = true,
    ): AvailabilityEstimate {
        var expected = 0.0
        val sides = segment.sides.map { capacity ->
            val reason = blockedReason(segment, capacity.side, at, zone, suspendedDates)
            val occupancy = (occupancyBySide[capacity.side] ?: 1.0).coerceIn(0.0, 1.0)
            val open = if (reason == null) capacity.spaces * (1.0 - occupancy) else 0.0
            expected += open
            SideAvailability(capacity.side, open.roundToInt(), capacity.spaces, reason)
        }
        return AvailabilityEstimate(
            sides = sides,
            totalSpots = sides.sumOf { it.estimatedSpots },
            probability = (1.0 - exp(-expected)).coerceAtMost(MAX_PROBABILITY),
            asOf = at,
            isSimulated = isSimulated,
        )
    }

    private fun blockedReason(
        segment: StreetSegment,
        side: StreetSide,
        at: Instant,
        zone: ZoneId,
        suspended: Set<LocalDate>,
    ): String? {
        val today = at.atZone(zone).toLocalDate()
        if (segment.construction.any { side in it.sides && today >= it.startDate && today <= it.endDate }) {
            return "Construction"
        }
        val restriction = segment.restrictions.firstOrNull { r ->
            r.side == side &&
                (r.window == null || CurbSchedule.activeAt(listOf(r.window), at, zone) != null)
        }
        if (restriction != null) return restriction.description
        val cleaning = CurbSchedule.windowsFor(segment.alternateSide, side)
        if (CurbSchedule.activeAt(cleaning, at, zone, suspended) != null) return "Street cleaning now"
        return null
    }

    /** 0 = red, 1 = green; saturates at [GREEN_AT] spaces. */
    fun colorScore(totalSpots: Int): Float = (totalSpots.toFloat() / GREEN_AT).coerceIn(0f, 1f)

    /** Map hue in degrees: 0 is red, 60 yellow, 120 green. */
    fun markerHue(totalSpots: Int): Float = colorScore(totalSpots) * 120f

    private const val GREEN_AT = 6
}

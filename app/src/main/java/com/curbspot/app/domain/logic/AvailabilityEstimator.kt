package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.AvailabilityEstimate
import com.curbspot.app.domain.model.CurbStretch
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

    /** Curb taken up by one parked car. */
    const val FEET_PER_SPACE = 20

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
            val curb = segment.curb.filter { it.side == capacity.side }
            val spaces: Int
            val reason: String?
            if (curb.isEmpty()) {
                spaces = capacity.spaces
                reason = blockedReason(segment, capacity.side, at, zone, suspendedDates)
            } else {
                val (legal, why) = legalSpaces(curb, at, zone, suspendedDates)
                spaces = legal
                reason = why
            }
            val occupancy = (occupancyBySide[capacity.side] ?: 1.0).coerceIn(0.0, 1.0)
            val open = if (reason == null) spaces * (1.0 - occupancy) else 0.0
            expected += open
            SideAvailability(capacity.side, open.roundToInt(), spaces, reason)
        }
        return AvailabilityEstimate(
            sides = sides,
            totalSpots = sides.sumOf { it.estimatedSpots },
            probability = (1.0 - exp(-expected)).coerceAtMost(MAX_PROBABILITY),
            asOf = at,
            isSimulated = isSimulated,
        )
    }

    /** Whole cars that fit on the stretches legal now, and if none, the main reason why. */
    private fun legalSpaces(
        curb: List<CurbStretch>,
        at: Instant,
        zone: ZoneId,
        suspended: Set<LocalDate>,
    ): Pair<Int, String?> {
        var spaces = 0
        var run = 0
        val reasons = mutableMapOf<String, Int>()
        for (stretch in curb) {
            val ban = stretch.bans.firstOrNull {
                it.window == null || CurbSchedule.activeAt(listOf(it.window), at, zone) != null
            }
            val reason = when {
                ban != null -> ban.description
                stretch.unclear -> "Check the posted signs"
                CurbSchedule.activeAt(stretch.cleaning, at, zone, suspended) != null -> "Street cleaning now"
                else -> null
            }
            if (reason == null) {
                // Neighbouring legal stretches hold cars across the post between them.
                run += stretch.feet - stretch.hydrantFeet
                // A hydrant splits the curb, so cars cannot straddle it.
                if (stretch.hydrantFeet > 0) {
                    spaces += run / FEET_PER_SPACE
                    run = 0
                }
            } else {
                spaces += run / FEET_PER_SPACE
                run = 0
                reasons[reason] = (reasons[reason] ?: 0) + stretch.feet
            }
        }
        spaces += run / FEET_PER_SPACE
        val why = if (spaces > 0) null else reasons.maxByOrNull { it.value }?.key ?: "No room to park"
        return spaces to why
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

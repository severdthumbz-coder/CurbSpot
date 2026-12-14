package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.ApproachStage
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.StreetReport
import java.util.Locale
import kotlin.math.roundToInt

object Approach {
    /** A fix rougher than this says too little about how far away the destination is. */
    const val WORST_ACCURACY_METERS = 150f
    private const val MOVED_METERS = 8.0
    private const val FEET_PER_METER = 3.28084

    /** The closest stage that has been reached and not yet announced. */
    fun due(distanceMeters: Double, alerted: Set<ApproachStage>): ApproachStage? {
        val reached = ApproachStage.entries.filter { distanceMeters <= it.meters }.minByOrNull { it.meters }
        return reached?.takeIf { it !in alerted }
    }

    /**
     * The direction moved since [anchor], and the point to measure the next one from. Short hops are
     * GPS noise, so they keep the old direction and the old anchor.
     */
    fun movement(anchor: GeoPoint?, next: GeoPoint, heading: Double?): Pair<GeoPoint, Double?> = when {
        anchor == null -> next to heading
        Geo.distanceMeters(anchor, next) < MOVED_METERS -> anchor to heading
        else -> next to StreetDirections.bearing(anchor, next)
    }

    fun distanceText(meters: Double): String {
        val miles = meters / Geo.ONE_MILE_METERS
        return if (miles >= 0.2) {
            String.format(Locale.US, "%.1f mi", miles)
        } else {
            "${(meters * FEET_PER_METER / 50).roundToInt() * 50} ft"
        }
    }

    /**
     * The estimate to read out: the destination's block, then the best other block if it has more.
     * [reports] starts with the destination's block.
     */
    fun parkingSummary(reports: List<StreetReport>): String {
        val first = reports.firstOrNull() ?: return "No parking estimate is available."
        val here = first.estimate.totalSpots
        val text = StringBuilder("About $here open on ${first.segment.streetName} at your destination.")
        val best = reports.drop(1).maxByOrNull { it.estimate.totalSpots }
        if (best != null && best.estimate.totalSpots > here) {
            text.append(" More on ${best.segment.displayName}: about ${best.estimate.totalSpots}.")
        }
        if (first.estimate.isSimulated) text.append(" Simulated estimate.")
        return text.toString()
    }
}

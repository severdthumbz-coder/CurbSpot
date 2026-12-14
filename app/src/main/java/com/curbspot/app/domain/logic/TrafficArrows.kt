package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.OneWayStreet
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

data class TrafficArrow(val point: GeoPoint, val heading: Double)

object TrafficArrows {

    /** The points in the direction of travel, or null unless the street is one-way. */
    fun travelPath(points: List<GeoPoint>, code: String): List<GeoPoint>? = when (code) {
        "FT" -> points
        "TF" -> points.asReversed()
        else -> null
    }

    /** Arrows every [spacingMeters] along each street, keeping the [limit] nearest to [center]. */
    fun arrows(
        streets: List<OneWayStreet>,
        spacingMeters: Double,
        center: GeoPoint,
        limit: Int,
    ): List<TrafficArrow> {
        val arrows = streets.flatMap { street ->
            val legs = street.path.zipWithNext()
            val total = legs.sumOf { (a, b) -> Geo.distanceMeters(a, b) }
            // A short block still gets one arrow, in its middle.
            var next = minOf(spacingMeters, total) / 2
            var walked = 0.0
            buildList {
                for ((a, b) in legs) {
                    val length = Geo.distanceMeters(a, b)
                    while (length > 0 && next <= walked + length) {
                        val heading = StreetDirections.bearing(a, b)
                        add(TrafficArrow(StreetDirections.move(a, heading, next - walked), heading))
                        next += spacingMeters
                    }
                    walked += length
                }
            }
        }
        return arrows.sortedBy { Geo.distanceMeters(center, it.point) }.take(limit)
    }

    /**
     * The direction of the closest one-way street that runs roughly along [axis], or null if there
     * is none within [maxMeters]. The axis test keeps a cross street at a corner from being picked.
     */
    fun travelHeadingNear(
        point: GeoPoint,
        axis: Double,
        streets: List<OneWayStreet>,
        maxMeters: Double = 25.0,
    ): Double? = streets.asSequence()
        .flatMap { it.path.zipWithNext().asSequence() }
        .map { (a, b) -> StreetDirections.bearing(a, b) to distanceToLeg(point, a, b) }
        .filter { (heading, distance) -> distance <= maxMeters && abs(cos((heading - axis) * PI / 180)) > 0.7 }
        .minByOrNull { it.second }
        ?.first

    private fun distanceToLeg(point: GeoPoint, a: GeoPoint, b: GeoPoint): Double {
        // Flat-earth metres around the point, which is ample over one block.
        val perLat = 111_320.0
        val perLng = perLat * cos(point.lat * PI / 180)
        val ax = (a.lng - point.lng) * perLng
        val ay = (a.lat - point.lat) * perLat
        val dx = (b.lng - a.lng) * perLng
        val dy = (b.lat - a.lat) * perLat
        val length = dx * dx + dy * dy
        val along = if (length == 0.0) 0.0 else (-(ax * dx + ay * dy) / length).coerceIn(0.0, 1.0)
        return hypot(ax + along * dx, ay + along * dy)
    }
}

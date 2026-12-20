package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.model.StreetLine
import com.curbspot.app.domain.model.ParkedPlace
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

    /**
     * A vehicle parked at [point], lined up with the closest of [lines] running roughly the way of
     * [heading] and, when [side] is known, drawn against that curb, level with where it is. The
     * estimated street angle can be well off, and a GPS point is often in the middle of the road.
     */
    fun parkedPlace(point: GeoPoint, heading: Double, side: StreetSide?, lines: List<StreetLine>): ParkedPlace? {
        fun aligned(a: GeoPoint, b: GeoPoint) =
            abs(cos((StreetDirections.bearing(a, b) - heading) * PI / 180)) > 0.7
        val near = lines.asSequence()
            .flatMap { line -> line.path.zipWithNext().asSequence().map { Triple(line, it.first, it.second) } }
            .map { it to distanceToLeg(point, it.second, it.third) }
            .filter { it.second <= NEAR_METERS }
            .toList()
        // A street with nothing running the estimated way beside it is more likely a cross street.
        if (near.none { aligned(it.first.second, it.first.third) }) return null
        // The nearest street wins. The estimated angle can be well off, so a street running the
        // wrong way only loses a little; at a corner it must not pull the car onto the cross street.
        val (line, a, b) = near
            .minByOrNull { (leg, d) -> d + if (aligned(leg.second, leg.third)) 0.0 else MISALIGNED_PENALTY_METERS }
            ?.first ?: return null
        val street = StreetDirections.bearing(a, b)
        val along = if (cos((street - heading) * PI / 180) >= 0) street else street + 180
        if (side == null) return ParkedPlace(point, along.mod(360.0))

        val compass = when (side) {
            StreetSide.NORTH -> 0.0
            StreetSide.EAST -> 90.0
            StreetSide.SOUTH -> 180.0
            StreetSide.WEST -> 270.0
        }
        // Of the two directions square to the street, the one that points to the chosen side.
        val across = listOf(street + 90, street - 90).maxBy { cos((it - compass) * PI / 180) }
        val width = (line.widthFeet?.takeIf { it > 0 } ?: USUAL_WIDTH_FEET) * METERS_PER_FOOT
        val out = maxOf(width / 2 - HALF_VEHICLE_METERS, 0.0)
        val onStreet = onLine(point, a, b)
        // How far toward the chosen curb the point already is. A point at the curb stays where it
        // is, so the picture matches the pin; one in the middle of the road is moved to the curb.
        val lateral = lateralMeters(point, onStreet, across)
        val shift = if (lateral in out * 0.5..out) lateral else out
        return ParkedPlace(StreetDirections.move(onStreet, across, shift), along.mod(360.0))
    }

    /** How far [point] lies from [onStreet] in the direction [bearing], in metres; negative if behind. */
    private fun lateralMeters(point: GeoPoint, onStreet: GeoPoint, bearing: Double): Double {
        val east = (point.lng - onStreet.lng) * 111_320.0 * cos(onStreet.lat * PI / 180)
        val north = (point.lat - onStreet.lat) * 111_320.0
        val radians = bearing * PI / 180
        return east * kotlin.math.sin(radians) + north * cos(radians)
    }

    /** The point of the leg level with [point]. */
    private fun onLine(point: GeoPoint, a: GeoPoint, b: GeoPoint): GeoPoint {
        val shrink = cos(point.lat * PI / 180)
        val ax = (a.lng - point.lng) * shrink
        val ay = a.lat - point.lat
        val dx = (b.lng - a.lng) * shrink
        val dy = b.lat - a.lat
        val length = dx * dx + dy * dy
        val t = if (length == 0.0) 0.0 else (-(ax * dx + ay * dy) / length).coerceIn(0.0, 1.0)
        return GeoPoint(a.lat + (b.lat - a.lat) * t, a.lng + (b.lng - a.lng) * t)
    }

    private const val NEAR_METERS = 25.0
    private const val MISALIGNED_PENALTY_METERS = 4.0
    private const val USUAL_WIDTH_FEET = 30.0
    private const val METERS_PER_FOOT = 0.3048
    private const val HALF_VEHICLE_METERS = 1.2

    /** How far [point] is from the nearest part of [path], in metres. */
    fun distanceToPath(point: GeoPoint, path: List<GeoPoint>): Double =
        path.zipWithNext().minOfOrNull { (a, b) -> distanceToLeg(point, a, b) } ?: Double.MAX_VALUE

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

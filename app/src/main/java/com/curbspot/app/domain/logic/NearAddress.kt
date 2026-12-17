package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.StreetSide
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/** One building's address, placed where the city has recorded it. */
data class AddressPoint(val number: String, val street: String, val point: GeoPoint)

/**
 * Words for where a pin is, such as "In front of 238 Pulaski St" or "Across from 238 Pulaski St".
 * Which side of the street a building is on comes from the street's line, not from odd and even
 * numbers, so it holds where numbering is irregular.
 */
object NearAddress {
    const val IN_FRONT_METERS = 12.0
    const val ACROSS_METERS = 30.0
    const val NEAR_METERS = 60.0

    /**
     * [side] is the side of the street the driver chose; without it the pin must sit clearly off the
     * street's line to tell which side it is. [line] is the street's centre line, if known.
     */
    fun describe(pin: GeoPoint, side: StreetSide?, points: List<AddressPoint>, line: List<GeoPoint>?): String? {
        val shrink = cos(pin.lat * Math.PI / 180)
        fun x(p: GeoPoint) = (p.lng - pin.lng) * shrink * METERS_PER_DEGREE
        fun y(p: GeoPoint) = (p.lat - pin.lat) * METERS_PER_DEGREE

        val nearest = points.minByOrNull { hypot(x(it.point), y(it.point)) } ?: return null
        if (hypot(x(nearest.point), y(nearest.point)) > NEAR_METERS) return null
        val onStreet = points.filter { it.street == nearest.street }
        fun name(a: AddressPoint) = "${a.number} ${tidy(a.street)}"

        val leg = line.orEmpty().zipWithNext().minByOrNull { (a, b) ->
            distanceToLeg(x(nearest.point), y(nearest.point), x(a), y(a), x(b), y(b))
        } ?: return "Near ${name(nearest)}"
        val (a, b) = leg
        val length = hypot(x(b) - x(a), y(b) - y(a))
        if (length == 0.0) return "Near ${name(nearest)}"
        val dx = (x(b) - x(a)) / length
        val dy = (y(b) - y(a)) / length
        // The left-hand normal; offset is how far a point lies along it from the line.
        fun offset(px: Double, py: Double) = -dy * (px - x(a)) + dx * (py - y(a))
        fun along(p: AddressPoint) = dx * x(p.point) + dy * y(p.point)

        val carSide = when {
            side != null -> {
                val (cx, cy) = compass(side)
                if (-dy * cx + dx * cy >= 0) 1 else -1
            }
            abs(offset(0.0, 0.0)) >= MIN_OFF_LINE_METERS -> if (offset(0.0, 0.0) > 0) 1 else -1
            else -> return "Near ${name(nearest)}"
        }
        fun sameSide(p: AddressPoint): Boolean = (offset(x(p.point), y(p.point)) > 0) == (carSide > 0)

        val front = onStreet.filter { sameSide(it) }.minByOrNull { abs(along(it)) }
        if (front != null && abs(along(front)) <= IN_FRONT_METERS) return "In front of ${name(front)}"
        val across = onStreet.filterNot { sameSide(it) }.minByOrNull { abs(along(it)) }
        if (across != null && abs(along(across)) <= ACROSS_METERS) return "Across from ${name(across)}"
        return "Near ${name(nearest)}"
    }

    /** "PULASKI ST" as "Pulaski St", and "1 AVE" as "1 Ave". */
    fun tidy(street: String): String = street.trim().lowercase(Locale.US).split(' ').filter { it.isNotEmpty() }
        .joinToString(" ") { word -> word.replaceFirstChar { if (it.isLetter()) it.titlecase(Locale.US) else it.toString() } }

    /** The address with where the pin is in front of it, keeping the rest of the geocoded line. */
    fun withPlace(place: String, geocoded: String?): String {
        val rest = geocoded?.substringAfter(',', "")?.trim().orEmpty()
        return if (rest.isEmpty()) place else "$place, $rest"
    }

    private fun compass(side: StreetSide): Pair<Double, Double> = when (side) {
        StreetSide.NORTH -> 0.0 to 1.0
        StreetSide.EAST -> 1.0 to 0.0
        StreetSide.SOUTH -> 0.0 to -1.0
        StreetSide.WEST -> -1.0 to 0.0
    }

    private fun distanceToLeg(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax
        val dy = by - ay
        val length = dx * dx + dy * dy
        val t = if (length == 0.0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / length).coerceIn(0.0, 1.0)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }

    private const val METERS_PER_DEGREE = 111_320.0
    private const val MIN_OFF_LINE_METERS = 3.0
}

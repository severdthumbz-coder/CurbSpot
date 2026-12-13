package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.GeoPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Bearings are degrees clockwise from north. */
object StreetDirections {
    private const val METERS_PER_DEGREE = 111_320.0
    private const val MANHATTAN_AVENUE = 29.0
    private const val MANHATTAN_CROSS_STREET = 119.0
    private val NUMBERED_STREET = Regex("""\d+(st|nd|rd|th)? (Street|St)\b""", RegexOption.IGNORE_CASE)
    private val AVENUE = Regex("""\b(Avenue|Ave)\b""", RegexOption.IGNORE_CASE)

    fun bearing(from: GeoPoint, to: GeoPoint): Double {
        val north = (to.lat - from.lat) * METERS_PER_DEGREE
        val east = (to.lng - from.lng) * METERS_PER_DEGREE * cos(from.lat * PI / 180)
        return (atan2(east, north) * 180 / PI + 360) % 360
    }

    /** An east-west street has north and south sides. */
    fun runsEastWest(bearing: Double): Boolean = abs(sin(bearing * PI / 180)) > abs(cos(bearing * PI / 180))

    fun move(from: GeoPoint, bearing: Double, meters: Double): GeoPoint {
        val radians = bearing * PI / 180
        return GeoPoint(
            from.lat + meters * cos(radians) / METERS_PER_DEGREE,
            from.lng + meters * sin(radians) / (METERS_PER_DEGREE * cos(from.lat * PI / 180)),
        )
    }

    /** Manhattan's grid only. The same names run other ways in the other boroughs. */
    fun manhattanBearing(streetName: String): Double? = when {
        NUMBERED_STREET.containsMatchIn(streetName) -> MANHATTAN_CROSS_STREET
        AVENUE.containsMatchIn(streetName) || streetName == "Broadway" -> MANHATTAN_AVENUE
        else -> null
    }
}

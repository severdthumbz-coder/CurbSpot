package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.StreetSide
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Which way a parked vehicle points. Assumes a two-way street, where it is parked on the right of
 * its direction of travel; there is no one-way data, so the driver can turn it around.
 */
object VehicleFacing {

    /** Degrees clockwise from north. */
    fun heading(side: StreetSide, segmentId: String?, reversed: Boolean): Double {
        val cardinal = when (side) {
            StreetSide.NORTH -> 270.0
            StreetSide.SOUTH -> 90.0
            StreetSide.EAST -> 0.0
            StreetSide.WEST -> 180.0
        }
        // Streets rarely run exactly along the compass, so follow the street's own angle if known.
        val street = bearingOf(segmentId)
        val along = if (street == null) {
            cardinal
        } else {
            listOf(street, street + 180).map { (it % 360 + 360) % 360 }.minBy { apart(it, cardinal) }
        }
        return if (reversed) (along + 180) % 360 else along
    }

    /** Which drawing to use: the front view faces down-left, the rear view up-right. */
    data class View(val rear: Boolean, val mirrored: Boolean)

    fun view(heading: Double): View {
        val radians = heading * PI / 180
        val rear = cos(radians) > 0.01
        val east = sin(radians)
        return View(rear, if (rear) east < -0.01 else east > 0.01)
    }

    /**
     * Whether the two-way assumption has to be turned around to follow [travel], the direction of
     * a one-way street. Null when the direction is unknown.
     */
    fun reversedFor(side: StreetSide, segmentId: String?, travel: Double?): Boolean? =
        travel?.let { apart(heading(side, segmentId, false), it) > 90 }

    fun compass(heading: Double): String {
        val names = listOf(
            "north", "north-east", "east", "south-east",
            "south", "south-west", "west", "north-west",
        )
        return names[(heading / 45).roundToInt().mod(8)]
    }

    private fun bearingOf(segmentId: String?): Double? {
        val parts = segmentId?.split('|') ?: return null
        return if (parts.size == 7 && parts[0] == "gen") parts[6].toDoubleOrNull() else null
    }

    private fun apart(a: Double, b: Double): Double {
        val difference = abs(a - b) % 360
        return if (difference > 180) 360 - difference else difference
    }
}

package com.curbspot.app.domain.model

import java.time.Instant

/** One metered space in a city's inventory. */
data class MeterSpace(
    val id: String,
    val block: String,
    val location: GeoPoint,
    val rate: String?,
    val timeLimit: String?,
)

/** A sensor's last known state of a space, and when it last changed. */
data class MeterReading(val spaceId: String, val vacant: Boolean, val changedAt: Instant)

data class LiveSpace(val id: String, val location: GeoPoint, val vacant: Boolean)

/** The sensor-equipped spaces of one block, as named by the city (such as "801 Wall St"). */
data class MeterBlock(
    val name: String,
    val spaces: List<LiveSpace>,
    val rate: String?,
    val timeLimit: String?,
    val distanceMeters: Double,
) {
    val vacant: Int get() = spaces.count { it.vacant }
    val reporting: Int get() = spaces.size
}

/** Observed, not simulated, availability around a point. */
sealed interface LiveParking {
    /** The city has no live feed here. */
    data object NotCovered : LiveParking

    /** There is a feed, but it could not be reached or read. */
    data object Unavailable : LiveParking

    /** [blocks] are nearest first, and empty where no sensor has reported lately. */
    data class Loaded(val blocks: List<MeterBlock>, val checkedAt: Instant) : LiveParking
}

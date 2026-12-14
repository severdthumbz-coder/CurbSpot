package com.curbspot.app.domain.model

import java.time.Instant

/** The two addresses a driver can name. Any number of others are plain favorites. */
enum class PlaceKind(val label: String) { HOME("Home"), WORK("Work") }

data class SavedPlace(val kind: PlaceKind, val cityId: String, val label: String, val location: GeoPoint)

/** A place to show parking around, chosen somewhere other than the search box. */
data class SearchTarget(val cityId: String, val label: String, val location: GeoPoint)

/**
 * Where the driver is heading. [location] is the address itself; [segmentIds] are the blocks to
 * report on as it gets close, the destination's block first.
 */
data class Destination(
    val cityId: String,
    val label: String,
    val location: GeoPoint,
    val segmentIds: List<String>,
)

/** How close to the destination an alert is given, measured in a straight line. */
enum class ApproachStage(val meters: Double) { NEAR(800.0), THERE(150.0) }

data class Trip(
    val destination: Destination,
    val startedAt: Instant,
    val position: GeoPoint? = null,
    /** Direction of movement, in degrees from north, or null until the car has moved. */
    val heading: Double? = null,
    val distanceMeters: Double? = null,
    val alerted: Set<ApproachStage> = emptySet(),
)

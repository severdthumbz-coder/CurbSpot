package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.GeoPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

object StreetSnap {
    private const val METERS_PER_DEGREE = 111_320.0

    /**
     * The closest point to [point] on any of the [lines] within [maxMeters]. With a street direction
     * in [axis], only pieces running that way count, so a corner address stays on its own street.
     */
    fun nearestPoint(
        point: GeoPoint,
        lines: List<List<GeoPoint>>,
        axis: Double?,
        maxMeters: Double = 60.0,
    ): GeoPoint? {
        // Flat-earth metres around the point, which is ample over one block.
        val perLng = METERS_PER_DEGREE * cos(point.lat * PI / 180)
        var best: GeoPoint? = null
        var bestDistance = maxMeters
        for (line in lines) {
            for ((a, b) in line.zipWithNext()) {
                if (axis != null && abs(cos((StreetDirections.bearing(a, b) - axis) * PI / 180)) < 0.7) continue
                val ax = (a.lng - point.lng) * perLng
                val ay = (a.lat - point.lat) * METERS_PER_DEGREE
                val dx = (b.lng - a.lng) * perLng
                val dy = (b.lat - a.lat) * METERS_PER_DEGREE
                val length = dx * dx + dy * dy
                val along = if (length == 0.0) 0.0 else (-(ax * dx + ay * dy) / length).coerceIn(0.0, 1.0)
                val distance = hypot(ax + along * dx, ay + along * dy)
                if (distance <= bestDistance) {
                    bestDistance = distance
                    best = GeoPoint(a.lat + (b.lat - a.lat) * along, a.lng + (b.lng - a.lng) * along)
                }
            }
        }
        return best
    }
}

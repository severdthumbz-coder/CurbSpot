package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.LiveParking
import com.curbspot.app.domain.model.LiveSpace
import com.curbspot.app.domain.model.MeterBlock
import com.curbspot.app.domain.model.MeterReading
import com.curbspot.app.domain.model.MeterSpace
import java.time.Duration
import java.time.Instant
import java.util.Locale

object LiveMeters {
    /**
     * A sensor that has not changed for longer than this is taken to be out of order. Many spaces
     * in the feed carry readings that are days or weeks old.
     */
    val MAX_AGE: Duration = Duration.ofHours(24)

    /** Joins the inventory with the sensor readings. Spaces without a recent reading are left out. */
    fun summarize(
        spaces: List<MeterSpace>,
        readings: List<MeterReading>,
        around: GeoPoint,
        now: Instant,
    ): List<MeterBlock> {
        val latest = readings.groupBy { it.spaceId }.mapValues { (_, all) -> all.maxBy { it.changedAt } }
        val oldest = now.minus(MAX_AGE)
        return spaces.distinctBy { it.id }
            .mapNotNull { space -> latest[space.id]?.takeIf { it.changedAt >= oldest }?.let { space to it } }
            .groupBy { (space, _) -> space.block }
            .map { (block, rows) ->
                MeterBlock(
                    name = title(block),
                    spaces = rows.map { (space, reading) -> LiveSpace(space.id, space.location, reading.vacant) },
                    rate = common(rows.map { it.first.rate }),
                    timeLimit = common(rows.map { it.first.timeLimit }),
                    distanceMeters = rows.minOf { Geo.distanceMeters(around, it.first.location) },
                )
            }
            .sortedBy { it.distanceMeters }
    }

    /** A sentence for an approach alert, or null when there is nothing observed to report. */
    fun announcement(live: LiveParking): String? {
        val blocks = (live as? LiveParking.Loaded)?.blocks?.takeIf { it.isNotEmpty() } ?: return null
        val vacant = blocks.sumOf { it.vacant }
        if (vacant == 0) return "Live sensors: no vacant metered spaces nearby."
        val closest = blocks.first { it.vacant > 0 }
        val spaces = if (vacant == 1) "metered space" else "metered spaces"
        return "Live sensors: $vacant vacant $spaces nearby, ${closest.vacant} at ${closest.name}."
    }

    /** "801 WALL ST" reads as "801 Wall St", and "28TH" as "28th". */
    fun title(block: String): String = block.trim().split(Regex("\\s+")).joinToString(" ") { word ->
        word.lowercase(Locale.US).replaceFirstChar { it.titlecase(Locale.US) }
    }

    private fun common(values: List<String?>): String? =
        values.filterNotNull().groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
}

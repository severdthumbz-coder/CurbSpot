package com.curbspot.app.data.source.mock

import com.curbspot.app.data.source.BlockGeometry
import com.curbspot.app.data.source.StreetGeometrySource
import com.curbspot.app.domain.logic.Geo
import com.curbspot.app.domain.logic.StreetDirections
import com.curbspot.app.domain.model.City
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.SideCapacity
import com.curbspot.app.domain.model.StreetSide
import java.util.Locale
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Deterministic per-block randomness: the same block always gets the same made-up attributes. */
internal fun seeded(vararg parts: Any): Random = Random(parts.joinToString("|").hashCode().toLong())

/**
 * MOCK. Street names are real and coordinates are approximate; everything else about a block is
 * invented. Unlisted destinations get generated blocks so search works anywhere in the three cities.
 */
class MockGeometrySource @Inject constructor() : StreetGeometrySource {

    override val cities = listOf(
        City("nyc", "New York", GeoPoint(40.7831, -73.9712), "America/New_York"),
        City("sf", "San Francisco", GeoPoint(37.7694, -122.4362), "America/Los_Angeles"),
        City("la", "Los Angeles", GeoPoint(34.0736, -118.3004), "America/Los_Angeles"),
    )

    private data class Seed(
        val city: String,
        val name: String,
        val lat: Double,
        val lng: Double,
        val bearing: Double,
    )

    private val seeds = listOf(
        Seed("nyc", "West 72nd Street", 40.7776, -73.9790, 119.0),
        Seed("nyc", "Amsterdam Avenue", 40.7805, -73.9797, 29.0),
        Seed("nyc", "West 84th Street", 40.7866, -73.9754, 119.0),
        Seed("nyc", "East 7th Street", 40.7262, -73.9842, 119.0),
        Seed("nyc", "Bedford Avenue", 40.7146, -73.9613, 10.0),
        Seed("nyc", "Court Street", 40.6881, -73.9936, 20.0),
        Seed("sf", "Valencia Street", 37.7599, -122.4214, 0.0),
        Seed("sf", "Irving Street", 37.7637, -122.4660, 90.0),
        Seed("sf", "Chestnut Street", 37.8005, -122.4369, 80.0),
        Seed("sf", "Hayes Street", 37.7764, -122.4244, 80.0),
        Seed("sf", "Clement Street", 37.7830, -122.4640, 90.0),
        Seed("la", "Abbot Kinney Boulevard", 33.9911, -118.4672, 140.0),
        Seed("la", "Larchmont Boulevard", 34.0745, -118.3236, 0.0),
        Seed("la", "Hillhurst Avenue", 34.1079, -118.2874, 0.0),
        Seed("la", "Broadway", 34.0467, -118.2516, 35.0),
        Seed("la", "Melrose Avenue", 34.0836, -118.3614, 90.0),
    )

    override suspend fun blocksAround(
        cityId: String,
        point: GeoPoint,
        streetName: String?,
        streetBearing: Double?,
    ): List<BlockGeometry> {
        val name = streetName?.replace("|", " ")?.takeIf { it.isNotBlank() } ?: "Unnamed street"
        val destination = generated(cityId, point, name, "destination block", streetBearing)
        val neighbours = neighbours(point, streetBearing).map { (location, label) ->
            generated(cityId, location, name, label, streetBearing)
        }
        val listed = seeds
            .filter { it.city == cityId && Geo.distanceMeters(point, GeoPoint(it.lat, it.lng)) < NEARBY_METERS }
            .map { listedBlock(it) }
        return listOf(destination) + neighbours + listed
    }

    /** Along the street when its direction is known; otherwise scattered around the point. */
    private fun neighbours(point: GeoPoint, bearing: Double?): List<Pair<GeoPoint, String>> {
        if (bearing == null) {
            return listOf(
                Triple(0.0011, 0.0004, "block north-east"),
                Triple(-0.0011, -0.0004, "block south-west"),
                Triple(0.0003, -0.0016, "block west"),
                Triple(-0.0003, 0.0016, "block east"),
            ).map { (dLat, dLng, label) -> GeoPoint(point.lat + dLat, point.lng + dLng) to label }
        }
        // Point the bearing east or north, so a positive distance always has the same name.
        val eastWest = StreetDirections.runsEastWest(bearing)
        val radians = bearing * PI / 180
        val forward = if ((if (eastWest) sin(radians) else cos(radians)) >= 0) bearing else bearing + 180
        val (ahead, behind) = if (eastWest) "east" to "west" else "north" to "south"
        return listOf(120, -120, 240, -240).map { meters ->
            StreetDirections.move(point, forward, meters.toDouble()) to
                "about ${abs(meters)} m ${if (meters > 0) ahead else behind}"
        }
    }

    override suspend fun block(id: String): BlockGeometry? {
        val parts = id.split('|')
        return when (parts.firstOrNull()) {
            "seed" -> seeds.firstOrNull { it.city == parts.getOrNull(1) && it.name == parts.getOrNull(2) }
                ?.let(::listedBlock)
            "gen" -> {
                // Six parts: saved by a version that did not record the street's direction.
                if (parts.size !in 6..7) return null
                val lat = parts[2].toDoubleOrNull() ?: return null
                val lng = parts[3].toDoubleOrNull() ?: return null
                build(id, parts[1], parts[4], parts[5], GeoPoint(lat, lng), parts.getOrNull(6)?.toDoubleOrNull())
            }
            else -> null
        }
    }

    override suspend fun findByName(cityId: String, query: String): BlockGeometry? {
        val needle = query.trim()
        if (needle.length < 3) return null
        return seeds.firstOrNull { it.city == cityId && it.name.contains(needle, ignoreCase = true) }
            ?.let(::listedBlock)
    }

    private fun listedBlock(seed: Seed): BlockGeometry = build(
        "seed|${seed.city}|${seed.name}", seed.city, seed.name, "sample block",
        GeoPoint(seed.lat, seed.lng), seed.bearing,
    )

    private fun generated(
        cityId: String,
        point: GeoPoint,
        name: String,
        label: String,
        bearing: Double?,
    ): BlockGeometry {
        val coordinates = String.format(Locale.US, "%.5f|%.5f", point.lat, point.lng)
        // Use the rounded coordinates so the block rebuilt from its id is identical.
        val (lat, lng) = coordinates.split('|').map(String::toDouble)
        val direction = bearing?.roundToInt()?.toString() ?: "-"
        return build(
            "gen|$cityId|$coordinates|$name|$label|$direction",
            cityId, name, label, GeoPoint(lat, lng), direction.toDoubleOrNull(),
        )
    }

    private fun build(
        id: String,
        cityId: String,
        name: String,
        label: String,
        point: GeoPoint,
        bearing: Double?,
    ): BlockGeometry {
        val random = seeded(id, "geometry")
        // Always draw the number, so the capacities below do not depend on the direction.
        val coin = random.nextBoolean()
        val eastWest = bearing?.let(StreetDirections::runsEastWest) ?: coin
        val pair = if (eastWest) {
            listOf(StreetSide.NORTH, StreetSide.SOUTH)
        } else {
            listOf(StreetSide.EAST, StreetSide.WEST)
        }
        return BlockGeometry(
            id, cityId, name, label, point, pair.map { SideCapacity(it, random.nextInt(8, 25)) },
            sidesVerified = bearing != null,
        )
    }

    private companion object {
        const val NEARBY_METERS = 1500.0
    }
}

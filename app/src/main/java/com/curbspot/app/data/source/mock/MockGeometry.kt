package com.curbspot.app.data.source.mock

import com.curbspot.app.data.source.BlockGeometry
import com.curbspot.app.data.source.StreetGeometrySource
import com.curbspot.app.domain.logic.Geo
import com.curbspot.app.domain.model.City
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.SideCapacity
import com.curbspot.app.domain.model.StreetSide
import java.util.Locale
import javax.inject.Inject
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

    private data class Seed(val city: String, val name: String, val lat: Double, val lng: Double)

    private val seeds = listOf(
        Seed("nyc", "West 72nd Street", 40.7776, -73.9790),
        Seed("nyc", "Amsterdam Avenue", 40.7805, -73.9797),
        Seed("nyc", "West 84th Street", 40.7866, -73.9754),
        Seed("nyc", "East 7th Street", 40.7262, -73.9842),
        Seed("nyc", "Bedford Avenue", 40.7146, -73.9613),
        Seed("nyc", "Court Street", 40.6881, -73.9936),
        Seed("sf", "Valencia Street", 37.7599, -122.4214),
        Seed("sf", "Irving Street", 37.7637, -122.4660),
        Seed("sf", "Chestnut Street", 37.8005, -122.4369),
        Seed("sf", "Hayes Street", 37.7764, -122.4244),
        Seed("sf", "Clement Street", 37.7830, -122.4640),
        Seed("la", "Abbot Kinney Boulevard", 33.9911, -118.4672),
        Seed("la", "Larchmont Boulevard", 34.0745, -118.3236),
        Seed("la", "Hillhurst Avenue", 34.1079, -118.2874),
        Seed("la", "Broadway", 34.0467, -118.2516),
        Seed("la", "Melrose Avenue", 34.0836, -118.3614),
    )

    override suspend fun blocksAround(cityId: String, point: GeoPoint, streetName: String?): List<BlockGeometry> {
        val name = streetName?.replace("|", " ")?.takeIf { it.isNotBlank() } ?: "Unnamed street"
        val destination = generated(cityId, point, name, "destination block")
        val neighbours = listOf(
            Triple(0.0011, 0.0004, "block north-east"),
            Triple(-0.0011, -0.0004, "block south-west"),
            Triple(0.0003, -0.0016, "block west"),
            Triple(-0.0003, 0.0016, "block east"),
        ).map { (dLat, dLng, label) ->
            generated(cityId, GeoPoint(point.lat + dLat, point.lng + dLng), name, label)
        }
        val listed = seeds
            .filter { it.city == cityId && Geo.distanceMeters(point, GeoPoint(it.lat, it.lng)) < NEARBY_METERS }
            .map { listedBlock(it) }
        return listOf(destination) + neighbours + listed
    }

    override suspend fun block(id: String): BlockGeometry? {
        val parts = id.split('|')
        return when (parts.firstOrNull()) {
            "seed" -> seeds.firstOrNull { it.city == parts.getOrNull(1) && it.name == parts.getOrNull(2) }
                ?.let(::listedBlock)
            "gen" -> {
                if (parts.size != 6) return null
                val lat = parts[2].toDoubleOrNull() ?: return null
                val lng = parts[3].toDoubleOrNull() ?: return null
                generated(parts[1], GeoPoint(lat, lng), parts[4], parts[5])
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

    private fun listedBlock(seed: Seed): BlockGeometry =
        build("seed|${seed.city}|${seed.name}", seed.city, seed.name, "sample block", GeoPoint(seed.lat, seed.lng))

    private fun generated(cityId: String, point: GeoPoint, name: String, label: String): BlockGeometry {
        val coordinates = String.format(Locale.US, "%.5f|%.5f", point.lat, point.lng)
        // Use the rounded coordinates so the block rebuilt from its id is identical.
        val (lat, lng) = coordinates.split('|').map(String::toDouble)
        return build("gen|$cityId|$coordinates|$name|$label", cityId, name, label, GeoPoint(lat, lng))
    }

    private fun build(id: String, cityId: String, name: String, label: String, point: GeoPoint): BlockGeometry {
        val random = seeded(id, "geometry")
        // Always draw the number, so the capacities below do not depend on the street name.
        val coin = random.nextBoolean()
        val pair = if (nycRunsEastWest(cityId, name) ?: coin) {
            listOf(StreetSide.NORTH, StreetSide.SOUTH)
        } else {
            listOf(StreetSide.EAST, StreetSide.WEST)
        }
        return BlockGeometry(id, cityId, name, label, point, pair.map { SideCapacity(it, random.nextInt(8, 25)) })
    }

    /**
     * A naming rule of thumb for New York: avenues run north-south, numbered streets east-west.
     * It has exceptions (parts of Queens, for one); real orientation comes from centerline data.
     */
    private fun nycRunsEastWest(cityId: String, name: String): Boolean? = when {
        cityId != "nyc" -> null
        NUMBERED_STREET.containsMatchIn(name) -> true
        AVENUE.containsMatchIn(name) || name == "Broadway" || name == "Court Street" -> false
        else -> null
    }

    private companion object {
        val NUMBERED_STREET = Regex("""\d+(st|nd|rd|th)? (Street|St)\b""", RegexOption.IGNORE_CASE)
        val AVENUE = Regex("""\b(Avenue|Ave)\b""", RegexOption.IGNORE_CASE)
        const val NEARBY_METERS = 1500.0
    }
}

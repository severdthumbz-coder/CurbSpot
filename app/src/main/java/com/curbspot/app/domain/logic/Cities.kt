package com.curbspot.app.domain.logic

import com.curbspot.app.domain.model.City
import com.curbspot.app.domain.model.GeoPoint

/**
 * The cities the app can be switched to. Only New York has real curb rules (NYC sign data) and
 * Los Angeles has real meter sensors; every other city here uses simulated rules.
 */
object Cities {
    val all = listOf(
        City("nyc", "New York", GeoPoint(40.7831, -73.9712), "America/New_York"),
        City("sf", "San Francisco", GeoPoint(37.7694, -122.4362), "America/Los_Angeles"),
        City("la", "Los Angeles", GeoPoint(34.0736, -118.3004), "America/Los_Angeles"),
        City("dc", "Washington, DC", GeoPoint(38.9072, -77.0369), "America/New_York"),
        City("chi", "Chicago", GeoPoint(41.8781, -87.6298), "America/Chicago"),
        City("bos", "Boston", GeoPoint(42.3601, -71.0589), "America/New_York"),
        City("phl", "Philadelphia", GeoPoint(39.9526, -75.1652), "America/New_York"),
        City("sea", "Seattle", GeoPoint(47.6062, -122.3321), "America/Los_Angeles"),
    )

    const val RADIUS_METERS = 60_000.0

    /** The city whose centre is closest to [point], if it is within [maxMeters] of it. */
    fun nearest(point: GeoPoint, maxMeters: Double = RADIUS_METERS, cities: List<City> = all): City? =
        cities.map { it to Geo.distanceMeters(point, it.center) }
            .filter { it.second < maxMeters }
            .minByOrNull { it.second }
            ?.first

    /** Cities whose curb rules come from real downloadable sign data in this app. */
    val withDownloads = setOf("nyc")

    fun name(cityId: String): String = all.firstOrNull { it.id == cityId }?.name ?: cityId

    fun zoneId(cityId: String): String = all.firstOrNull { it.id == cityId }?.timeZoneId ?: "America/New_York"
}

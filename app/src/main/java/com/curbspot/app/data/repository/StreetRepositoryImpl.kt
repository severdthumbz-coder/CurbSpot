package com.curbspot.app.data.repository

import com.curbspot.app.data.source.BlockGeometry
import com.curbspot.app.data.source.CurbRulesSource
import com.curbspot.app.data.source.OccupancySource
import com.curbspot.app.data.source.RoadAttributesSource
import com.curbspot.app.data.source.StreetGeometrySource
import com.curbspot.app.data.source.StreetWorksSource
import com.curbspot.app.domain.logic.AvailabilityEstimator
import com.curbspot.app.domain.model.City
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.SideCapacity
import com.curbspot.app.domain.model.StreetReport
import com.curbspot.app.domain.model.StreetSegment
import com.curbspot.app.domain.repository.GeocodingRepository
import com.curbspot.app.domain.repository.StreetRepository
import com.curbspot.app.domain.repository.TrafficDirectionRepository
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Joins the city feeds into street reports. A live implementation should add caching, timeouts and
 * a "data unavailable" result here; the mocks never fail or block.
 */
@Singleton
class StreetRepositoryImpl @Inject constructor(
    private val geometry: StreetGeometrySource,
    private val occupancy: OccupancySource,
    private val curbRules: CurbRulesSource,
    private val works: StreetWorksSource,
    private val road: RoadAttributesSource,
    private val geocoding: GeocodingRepository,
    private val traffic: TrafficDirectionRepository,
    private val clock: Clock,
) : StreetRepository {

    override fun cities(): List<City> = geometry.cities

    override fun city(cityId: String): City =
        geometry.cities.firstOrNull { it.id == cityId } ?: geometry.cities.first()

    override suspend fun search(
        cityId: String,
        destination: GeoPoint,
        streetName: String?,
        streetBearing: Double?,
    ): List<StreetReport> =
        geometry.blocksAround(cityId, destination, streetName, streetBearing).map { report(it) }

    override suspend fun blockAt(cityId: String, point: GeoPoint): StreetReport? {
        val street = geocoding.streetAt(point, city(cityId)) ?: return null
        val name = street.streetName ?: return null
        // On the centerline, so that the block is the same from either sidewalk.
        val onStreet = traffic.curbPoint(point, street.streetBearing) ?: point
        return geometry.blocksAround(cityId, onStreet, name, street.streetBearing)
            .firstOrNull()?.let { report(it) }
    }

    override suspend fun nearby(cityId: String, center: GeoPoint): List<StreetReport> {
        val street = geocoding.streetAt(center, city(cityId))
        return geometry.blocksAround(cityId, center, street?.streetName, street?.streetBearing)
            .map { report(it) }
    }

    override suspend fun report(segmentId: String): StreetReport? =
        geometry.block(segmentId)?.let { report(named(it)) }

    /** Ids saved by earlier versions can carry a placeholder instead of the street's name. */
    private suspend fun named(block: BlockGeometry): BlockGeometry {
        if (block.streetName != PLACEHOLDER_NAME) return block
        val street = geocoding.streetAt(block.location, city(block.cityId))?.streetName
        return block.copy(streetName = street ?: "Unnamed street")
    }

    override suspend fun findStreet(cityId: String, query: String): StreetReport? =
        geometry.findByName(cityId, query)?.let { report(it) }

    override suspend fun suspendedDates(cityId: String): Set<LocalDate> = curbRules.suspendedDates(cityId)

    private suspend fun report(block: BlockGeometry): StreetReport {
        val zone = ZoneId.of(city(block.cityId).timeZoneId)
        val now = clock.instant()
        val rules = curbRules.rules(block)
        val attributes = road.attributes(block)
        // Real signs also settle which sides the block has. Made-up works and schools would only
        // contradict them, so they are left out.
        val posted = rules.stretches.isNotEmpty()
        val sides = if (!posted) {
            block.sides
        } else {
            rules.stretches.groupBy { it.side }.map { (side, curb) ->
                SideCapacity(side, curb.sumOf { it.feet - it.hydrantFeet } / AvailabilityEstimator.FEET_PER_SPACE)
            }.sortedBy { it.side }
        }
        val segment = StreetSegment(
            id = block.id,
            cityId = block.cityId,
            streetName = block.streetName,
            blockLabel = block.blockLabel,
            location = block.location,
            sides = sides,
            alternateSide = rules.alternateSide,
            restrictions = rules.restrictions,
            construction = if (posted) emptyList() else works.construction(block, now.atZone(zone).toLocalDate()),
            signs = rules.signs,
            schoolParking = rules.schoolParking,
            speedLimitMph = attributes.speedLimitMph,
            speedBumps = attributes.speedBumps,
            publicParking = rules.publicParking,
            sidesVerified = posted || block.sidesVerified,
            curb = rules.stretches,
            hydrants = rules.hydrants,
        )
        val estimate = AvailabilityEstimator.estimate(
            segment = segment,
            occupancyBySide = occupancy.occupancy(block, now),
            at = now,
            zone = zone,
            suspendedDates = curbRules.suspendedDates(block.cityId),
            isSimulated = occupancy.isSimulated,
        )
        return StreetReport(segment, estimate)
    }

    private companion object {
        const val PLACEHOLDER_NAME = "Demo street"
    }
}

package com.curbspot.app.data.source

import com.curbspot.app.domain.model.AlternateSideRule
import com.curbspot.app.domain.model.City
import com.curbspot.app.domain.model.ConstructionNotice
import com.curbspot.app.domain.model.CurbStretch
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.PublicParking
import com.curbspot.app.domain.model.Restriction
import com.curbspot.app.domain.model.SchoolParking
import com.curbspot.app.domain.model.SideCapacity
import com.curbspot.app.domain.model.Sign
import com.curbspot.app.domain.model.StreetSide
import java.time.Instant
import java.time.LocalDate

/*
 * ============================ LIVE CITY DATA PLUGS IN HERE ============================
 * Implement any of these interfaces against a real feed and change its binding in
 * di/DataModule.kt. Feeds can be replaced one at a time; no screen or ViewModel changes.
 * See README.md, "Where real data would come from".
 * ======================================================================================
 */

data class BlockGeometry(
    val id: String,
    val cityId: String,
    val streetName: String,
    val blockLabel: String,
    val location: GeoPoint,
    val sides: List<SideCapacity>,
    val sidesVerified: Boolean = true,
)

data class CurbRules(
    val alternateSide: List<AlternateSideRule>,
    val restrictions: List<Restriction>,
    val signs: List<Sign>,
    val schoolParking: List<SchoolParking>,
    val publicParking: PublicParking?,
    /** Set only when the rules come from real sign data. */
    val stretches: List<CurbStretch> = emptyList(),
    val hydrants: List<GeoPoint>? = null,
)

data class RoadAttributes(val speedLimitMph: Int, val speedBumps: Int)

/** LIVE FEED: street centerlines and curb capacity. */
interface StreetGeometrySource {
    val cities: List<City>
    suspend fun blocksAround(
        cityId: String,
        point: GeoPoint,
        streetName: String?,
        streetBearing: Double? = null,
    ): List<BlockGeometry>
    suspend fun block(id: String): BlockGeometry?
    /** A known street whose name contains [query]; used when address geocoding fails. */
    suspend fun findByName(cityId: String, query: String): BlockGeometry?
}

/** LIVE FEED: parking sensors, meter occupancy or a commercial availability API. */
interface OccupancySource {
    /** True while values are generated rather than observed; drives the "demo" banner. */
    val isSimulated: Boolean

    /** Share of spaces occupied (0..1) per side. */
    suspend fun occupancy(block: BlockGeometry, at: Instant): Map<StreetSide, Double>
}

/** LIVE FEED: posted regulations, signage, meter zones and the suspension calendar. */
interface CurbRulesSource {
    suspend fun rules(block: BlockGeometry): CurbRules
    suspend fun suspendedDates(cityId: String): Set<LocalDate>
}

/** LIVE FEED: street-works permits and closures. */
interface StreetWorksSource {
    suspend fun construction(block: BlockGeometry, on: LocalDate): List<ConstructionNotice>
}

/** LIVE FEED: speed limit and traffic-calming inventories. */
interface RoadAttributesSource {
    suspend fun attributes(block: BlockGeometry): RoadAttributes
}

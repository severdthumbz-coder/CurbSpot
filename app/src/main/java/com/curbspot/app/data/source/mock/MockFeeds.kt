package com.curbspot.app.data.source.mock

import com.curbspot.app.data.source.BlockGeometry
import com.curbspot.app.data.source.CurbRules
import com.curbspot.app.data.source.CurbRulesSource
import com.curbspot.app.data.source.OccupancySource
import com.curbspot.app.data.source.RoadAttributes
import com.curbspot.app.data.source.RoadAttributesSource
import com.curbspot.app.data.source.StreetWorksSource
import com.curbspot.app.domain.model.AlternateSideRule
import com.curbspot.app.domain.model.ConstructionNotice
import com.curbspot.app.domain.model.PublicParking
import com.curbspot.app.domain.model.Restriction
import com.curbspot.app.domain.model.SchoolParking
import com.curbspot.app.domain.model.Sign
import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.model.WeeklyWindow
import java.time.DayOfWeek
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.TUESDAY
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import javax.inject.Inject

private val WEEKDAYS = setOf(MONDAY, TUESDAY, DayOfWeek.WEDNESDAY, THURSDAY, FRIDAY)

/** MOCK occupancy: a stable base level per block, shifted by hour of day. Nothing here is observed. */
class MockOccupancySource @Inject constructor() : OccupancySource {
    override val isSimulated = true

    override suspend fun occupancy(block: BlockGeometry, at: Instant): Map<StreetSide, Double> {
        val zone = if (block.cityId == "nyc") "America/New_York" else "America/Los_Angeles"
        val local = at.atZone(ZoneId.of(zone))
        val demand = when (local.hour) {
            in 0..5 -> 0.08
            in 6..9 -> -0.05
            in 10..15 -> 0.02
            in 16..20 -> 0.10
            else -> 0.06
        }
        val base = seeded(block.id, "demand").nextDouble(0.55, 0.95)
        return block.sides.associate { side ->
            val jitter = seeded(block.id, side.side, local.dayOfWeek, local.hour).nextDouble(-0.10, 0.10)
            side.side to (base + demand + jitter).coerceIn(0.0, 1.0)
        }
    }
}

/** MOCK curb rules. They are not the posted rules of any real street. */
class MockCurbRulesSource @Inject constructor() : CurbRulesSource {

    override suspend fun rules(block: BlockGeometry): CurbRules {
        val random = seeded(block.id, "rules")
        val (first, second) = block.sides.map { it.side }

        val alternateSide = if (random.nextInt(4) == 0) {
            emptyList()
        } else {
            val morning = LocalTime.of(8, 30) to LocalTime.of(10, 0)
            val midday = LocalTime.of(11, 30) to LocalTime.of(13, 0)
            listOf(
                AlternateSideRule(first, WeeklyWindow(setOf(MONDAY, THURSDAY), morning.first, morning.second)),
                AlternateSideRule(second, WeeklyWindow(setOf(TUESDAY, FRIDAY), midday.first, midday.second)),
            )
        }

        val restrictions = buildList {
            if (random.nextInt(4) == 0) {
                add(Restriction(first, "No standing (bus stop zone)", null))
            }
            if (random.nextInt(3) == 0) {
                add(Restriction(second, "No standing, rush hour", WeeklyWindow(WEEKDAYS, LocalTime.of(16, 0), LocalTime.of(19, 0))))
            }
        }

        val school = if (random.nextInt(4) == 0) {
            listOf(
                SchoolParking(
                    schoolName = "Sample Elementary School",
                    side = first,
                    permitted = random.nextBoolean(),
                    condition = "School days 7:00 AM to 4:00 PM",
                ),
            )
        } else {
            emptyList()
        }

        val meter = if (random.nextInt(3) != 0) {
            PublicParking(
                zoneId = "DEMO-${block.cityId.uppercase()}-${random.nextInt(10_000, 100_000)}",
                ratePerHourCents = listOf(200L, 275L, 350L, 450L)[random.nextInt(4)],
                maxStayMinutes = listOf(60, 120, 240)[random.nextInt(3)],
            )
        } else {
            null
        }

        val signs = buildList {
            alternateSide.forEach { add(Sign(it.side, "No parking during street cleaning")) }
            restrictions.forEach { add(Sign(it.side, it.description)) }
            meter?.let { add(Sign(first, "Pay to park, zone ${it.zoneId}")) }
            school.forEach {
                add(Sign(it.side, if (it.permitted) "School zone: parking permitted" else "School zone: no parking"))
            }
        }

        // A school that forbids parking is also a restriction, so estimates honour it.
        val schoolRestrictions = school.filterNot { it.permitted }.map {
            Restriction(it.side, "No parking in front of school", WeeklyWindow(WEEKDAYS, LocalTime.of(7, 0), LocalTime.of(16, 0)))
        }

        return CurbRules(alternateSide, restrictions + schoolRestrictions, signs, school, meter)
    }

    /** Fixed-date US holidays only, as a stand-in for a city's published suspension calendar. */
    override suspend fun suspendedDates(cityId: String): Set<LocalDate> {
        val year = LocalDate.now(ZoneOffset.UTC).year
        return (year..year + 1).flatMap {
            listOf(LocalDate.of(it, 1, 1), LocalDate.of(it, 7, 4), LocalDate.of(it, 12, 25))
        }.toSet()
    }
}

class MockStreetWorksSource @Inject constructor() : StreetWorksSource {
    override suspend fun construction(block: BlockGeometry, on: LocalDate): List<ConstructionNotice> {
        val random = seeded(block.id, "works")
        if (random.nextInt(6) != 0) return emptyList()
        return listOf(
            ConstructionNotice(
                description = "Utility work, curb lane closed",
                sides = setOf(block.sides[random.nextInt(block.sides.size)].side),
                startDate = on.minusDays(3),
                endDate = on.plusDays(10),
            ),
        )
    }
}

class MockRoadAttributesSource @Inject constructor() : RoadAttributesSource {
    override suspend fun attributes(block: BlockGeometry): RoadAttributes {
        val random = seeded(block.id, "road")
        return RoadAttributes(speedLimitMph = listOf(20, 25, 25, 30)[random.nextInt(4)], speedBumps = random.nextInt(4))
    }
}

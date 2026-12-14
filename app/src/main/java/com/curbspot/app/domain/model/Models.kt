package com.curbspot.app.domain.model

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

data class GeoPoint(val lat: Double, val lng: Double)

/** [timeZoneId] matters: curb rules are always evaluated in the city's local time, not the phone's. */
data class City(val id: String, val name: String, val center: GeoPoint, val timeZoneId: String)

/**
 * Left and right depend on the direction of travel, so each compass side is described for both.
 * That stays correct on one-way and two-way streets; the app has no traffic-direction data.
 */
enum class StreetSide(val label: String, private val rightHeading: String, private val leftHeading: String) {
    NORTH("North side", "west", "east"),
    SOUTH("South side", "east", "west"),
    EAST("East side", "north", "south"),
    WEST("West side", "south", "north");

    val opposite: StreetSide
        get() = when (this) {
            NORTH -> SOUTH
            SOUTH -> NORTH
            EAST -> WEST
            WEST -> EAST
        }

    val drivingHint: String get() = "On your right heading $rightHeading, on your left heading $leftHeading"
}

/** A weekly recurring window. An [end] at or before [start] means the window runs past midnight. */
data class WeeklyWindow(val days: Set<DayOfWeek>, val start: LocalTime, val end: LocalTime)

data class AlternateSideRule(val side: StreetSide, val window: WeeklyWindow)

/** No-standing / no-parking zone. A null [window] means the restriction applies at all times. */
data class Restriction(val side: StreetSide, val description: String, val window: WeeklyWindow?)

data class ConstructionNotice(
    val description: String,
    val sides: Set<StreetSide>,
    val startDate: LocalDate,
    val endDate: LocalDate,
)

data class Sign(val side: StreetSide, val text: String)

data class SchoolParking(
    val schoolName: String,
    val side: StreetSide,
    val permitted: Boolean,
    val condition: String,
)

data class PublicParking(val zoneId: String, val ratePerHourCents: Long, val maxStayMinutes: Int?)

data class SideCapacity(val side: StreetSide, val spaces: Int)

/** A time a car may not be on a stretch of curb. A null [window] means never. */
data class CurbBan(val description: String, val window: WeeklyWindow?)

/** Parking for at most [hours] while [window] runs. */
data class TimeLimit(val hours: Int, val window: WeeklyWindow)

/** A length of one curb to which the same posted rules apply. */
data class CurbStretch(
    val side: StreetSide,
    val feet: Int,
    val bans: List<CurbBan> = emptyList(),
    val cleaning: List<WeeklyWindow> = emptyList(),
    val meterHours: Int? = null,
    /** A sign here could not be read, so no space on it is counted. */
    val unclear: Boolean = false,
    val limits: List<TimeLimit> = emptyList(),
    /** How much of this length is within 15 ft of a fire hydrant. */
    val hydrantFeet: Int = 0,
)

data class StreetSegment(
    val id: String,
    val cityId: String,
    val streetName: String,
    val blockLabel: String,
    val location: GeoPoint,
    val sides: List<SideCapacity>,
    val alternateSide: List<AlternateSideRule>,
    val restrictions: List<Restriction>,
    val construction: List<ConstructionNotice>,
    val signs: List<Sign>,
    val schoolParking: List<SchoolParking>,
    val speedLimitMph: Int,
    val speedBumps: Int,
    val publicParking: PublicParking?,
    /** False when the street's direction is a guess, so the compass names of its sides may be wrong. */
    val sidesVerified: Boolean = true,
    /** Rules by stretch of curb, from posted-sign data; empty where the rules are made up. */
    val curb: List<CurbStretch> = emptyList(),
    /** Fire hydrants near the block; null if they were not looked up. */
    val hydrants: List<GeoPoint>? = null,
) {
    val rulesArePosted: Boolean get() = curb.isNotEmpty()
    val hasUnreadSigns: Boolean get() = curb.any { it.unclear }
    val displayName: String get() = "$streetName ($blockLabel)"
}

data class SideAvailability(
    val side: StreetSide,
    val estimatedSpots: Int,
    val spaces: Int,
    /** Why the side is currently unusable, or null if parking is allowed. */
    val blockedReason: String?,
)

data class AvailabilityEstimate(
    val sides: List<SideAvailability>,
    val totalSpots: Int,
    /** Chance of finding at least one space, 0..1. */
    val probability: Double,
    val asOf: Instant,
    val isSimulated: Boolean,
) {
    /** Sides where parking is allowed now: no construction, no-standing rule or cleaning. */
    val usableSides: List<StreetSide> get() = sides.filter { it.blockedReason == null }.map { it.side }
}

data class StreetReport(val segment: StreetSegment, val estimate: AvailabilityEstimate)

/** [streetBearing] is the direction the street runs, in degrees from north, or null if unknown. */
data class Place(
    val label: String,
    val location: GeoPoint,
    val streetName: String?,
    val streetBearing: Double? = null,
)

data class LocationFix(val point: GeoPoint, val accuracyMeters: Float?)

data class ParkingSession(
    val id: Long = 0,
    val segmentId: String?,
    val cityId: String,
    val address: String,
    val location: GeoPoint,
    val accuracyMeters: Float?,
    val side: StreetSide?,
    val parkingZoneId: String?,
    val timeZoneId: String,
    val startedAt: Instant,
    val expectedEndAt: Instant,
    val endedAt: Instant?,
    val costCents: Long,
    /** Snapshot of the cleaning rules for the parked side, so reminders survive reboot while offline. */
    val cleaningWindows: List<WeeklyWindow>,
    val expiryNotified: Boolean = false,
    /** Start of the last cleaning window we already warned about. */
    val cleaningNotifiedFor: Instant? = null,
    val note: String = "",
    /** A photo in the app's private storage. */
    val photoPath: String? = null,
    /** The driver turned the vehicle around, as is needed on some one-way streets. */
    val facingReversed: Boolean = false,
    /** Times parking is banned on the parked side, from posted signs. */
    val banWindows: List<WeeklyWindow> = emptyList(),
    val timeLimits: List<TimeLimit> = emptyList(),
    /** Every sign on the parked side was read, so a "move by" time can be given. */
    val signsRead: Boolean = false,
    /** The driver said when they expect to leave; otherwise [expectedEndAt] is only the default. */
    val timeChosen: Boolean = false,
    /** When a temporary sign the driver noted says to be gone, and their photo of it. */
    val tempMoveBy: Instant? = null,
    val tempSignPhoto: String? = null,
) {
    val isActive: Boolean get() = endedAt == null
}

data class Favorite(
    val id: Long = 0,
    val segmentId: String?,
    val cityId: String,
    val label: String,
    val location: GeoPoint,
    val createdAt: Instant,
    val lastAlertAt: Instant? = null,
)

data class Vehicle(
    val vin: String,
    val make: String,
    val model: String,
    val year: Int?,
    val color: String,
    val plate: String,
    val plateRegion: String,
)

enum class ThemeMode(val label: String) { SYSTEM("System"), DAY("Day"), NIGHT("Night") }

/** The picture that marks the parked vehicle on the map. */
enum class VehicleType(val label: String) {
    SEDAN("Sedan"),
    SUV("SUV"),
    SUV_BLACK("Black SUV"),
    VAN("Van"),
    PICKUP("Pickup"),
    MOTORCYCLE("Motorcycle"),
    MOPED("Moped"),
    BICYCLE("Bicycle"),
    ESCOOTER("E-scooter"),
    SPORTS("Sports car"),
    BUS("School bus"),
    ELECTRIC_CAR("Electric car"),
    ELECTRIC_TRUCK("Electric truck"),
}

/** One block of a one-way street, with its points in the direction of travel. */
data class OneWayStreet(val path: List<GeoPoint>)

/** The centre line of a street of either kind, with its width from curb to curb where known. */
data class StreetLine(val path: List<GeoPoint>, val widthFeet: Double? = null)

/** Where to draw a parked vehicle, and the way it points. */
data class ParkedPlace(val point: GeoPoint, val heading: Double)

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val cityId: String = "nyc",
    val cleaningLeadMinutes: Int = 60,
    val expiryLeadMinutes: Int = 10,
    val nearbyAlertsEnabled: Boolean = true,
    /** The paired device whose disconnection means "I probably just parked". */
    val carDeviceAddress: String? = null,
    val carDeviceName: String? = null,
    /** Null keeps the plain map marker. */
    val vehicleType: VehicleType? = null,
    /** False until the guided tour has been finished or skipped. */
    val tourSeen: Boolean = false,
)

package com.curbspot.app.ui.parkhere

import com.curbspot.app.domain.logic.NearAddress
import com.curbspot.app.domain.logic.ShareMessage
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import com.curbspot.app.domain.repository.TrafficDirectionRepository
import com.curbspot.app.domain.logic.VehicleFacing
import com.curbspot.app.domain.logic.TrafficArrows
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.curbspot.app.domain.ParkingSessionManager
import com.curbspot.app.domain.logic.CurbSchedule
import com.curbspot.app.domain.logic.Geo
import com.curbspot.app.domain.logic.LocationSampling
import com.curbspot.app.domain.logic.Money
import com.curbspot.app.domain.logic.MoveByRules
import com.curbspot.app.domain.logic.bestFix
import com.curbspot.app.domain.model.AlternateSideRule
import com.curbspot.app.domain.model.CurbStretch
import com.curbspot.app.data.repository.Nyc311Key
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.LocationFix
import com.curbspot.app.domain.model.ParkingSession
import com.curbspot.app.domain.model.StreetReport
import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.repository.GeocodingRepository
import com.curbspot.app.domain.repository.LocationRepository
import com.curbspot.app.domain.repository.SessionRepository
import com.curbspot.app.domain.repository.SettingsRepository
import com.curbspot.app.domain.repository.StreetRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ParkForm(
    val loading: Boolean = true,
    val address: String = "",
    /** True when the address came from reverse geocoding, so a new fix may replace it. */
    val addressIsAuto: Boolean = false,
    val cityId: String = "",
    val timeZoneId: String = "",
    val segmentId: String? = null,
    val zoneId: String? = null,
    val sides: List<StreetSide> = emptyList(),
    val side: StreetSide? = null,
    val rules: List<AlternateSideRule> = emptyList(),
    val sidesVerified: Boolean = true,
    val maxStayMinutes: Int? = null,
    val durationMinutes: Int = 60,
    /** The driver set the duration rather than leaving the default. */
    val durationChosen: Boolean = false,
    /** Aim to leave a little before the legal limit instead of after a set duration. */
    val beforeLimit: Boolean = false,
    val cost: String = "",
    val spotLocation: GeoPoint? = null,
    val fix: LocationFix? = null,
    /** Where the driver put the pin by hand; it outranks every other source. */
    val adjusted: GeoPoint? = null,
    /** The driver's choice between the spot and GPS, or null to decide by distance. */
    val useSpotChoice: Boolean? = null,
    val locating: Boolean = false,
    val note: String = "",
    val facingReversed: Boolean = false,
    /** True when the direction came from one-way street data. */
    val oneWay: Boolean = false,
    /** The driver turned the vehicle, so street data no longer overrides it. */
    val turnedByDriver: Boolean = false,
    val error: String? = null,
    /** The block was found from the car's position, not chosen from search. */
    val fromPin: Boolean = false,
    val findingBlock: Boolean = false,
    val blockStreet: String = "",
    val rulesArePosted: Boolean = false,
    /** The block's posted rules by stretch of curb; empty without sign data. */
    val curb: List<CurbStretch> = emptyList(),
    val hydrants: List<GeoPoint>? = null,
) {
    /** What will be saved as the car's position. */
    val carLocation: GeoPoint?
        get() = adjusted ?: if (useSpotLocation) spotLocation else fix?.point ?: spotLocation

    val useSpotLocation: Boolean get() = useSpotChoice ?: farFromSpot

    val farFromSpot: Boolean
        get() = spotLocation != null && fix != null &&
            Geo.distanceMeters(spotLocation, fix.point) > FAR_METERS

    companion object {
        const val FAR_METERS = 300.0
    }
}

/** Loading is distinct from "no session", so the form never flashes over a running timer. */
data class ActiveState(val loaded: Boolean = false, val session: ParkingSession? = null)

@HiltViewModel
class ParkHereViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val streets: StreetRepository,
    private val sessions: SessionRepository,
    private val manager: ParkingSessionManager,
    private val location: LocationRepository,
    private val geocoding: GeocodingRepository,
    private val traffic: TrafficDirectionRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
    keys: Nyc311Key,
) : ViewModel() {

    /** Whether snow and emergency suspensions can be checked, which needs a 311 key. */
    val hasSuspensionKey = keys.entered.map { keys.available() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), keys.available())

    private val segmentArg: String? = savedState["segmentId"]
    private val historyArg: Long? = savedState.get<String>("historyId")?.toLongOrNull()
    private val labelArg: String? = savedState["label"]

    /** Where the pushpin stood when the driver tapped "Park here" on the Search map. */
    private val pinArg: GeoPoint? = run {
        val lat = savedState.get<String>("lat")?.toDoubleOrNull()
        val lng = savedState.get<String>("lng")?.toDoubleOrNull()
        if (lat != null && lng != null) GeoPoint(lat, lng) else null
    }

    private val openedForSpot = segmentArg != null || historyArg != null
    private var startedHere = false

    /** The driver asked to park somewhere else while a session is still running. */
    val blockedByActiveSession: Boolean get() = openedForSpot && !startedHere

    private val _form = MutableStateFlow(ParkForm())
    val form = _form.asStateFlow()

    val active = sessions.active.map { ActiveState(true, it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActiveState())

    init {
        // Exactly the spot the pin showed, not a fresh GPS reading that may land a few metres off.
        if (pinArg != null) _form.update { it.copy(adjusted = pinArg) }
        viewModelScope.launch { prefill() }
        viewModelScope.launch { followTraffic() }
        viewModelScope.launch { followPin() }
    }

    /** With no spot chosen from search, finds the block the car is on so a side can be picked. */
    private suspend fun followPin() {
        _form.map { Triple(it.loading, it.locating, it.carLocation) }
            .distinctUntilChanged()
            .collectLatest { (loading, locating, point) ->
                if (loading || locating || point == null) return@collectLatest
                val before = _form.value
                if (before.segmentId != null && !before.fromPin) return@collectLatest
                delay(300)
                _form.update { it.copy(findingBlock = true) }
                try {
                    linkBlock(streets.blockAt(before.cityId, point))
                } finally {
                    _form.update { it.copy(findingBlock = false) }
                }
            }
    }

    private fun linkBlock(report: StreetReport?) {
        val segment = report?.segment
        if (segment == null) {
            // Better no block than the one the pin has just left.
            _form.update {
                if (!it.fromPin) {
                    it
                } else {
                    it.copy(fromPin = false, segmentId = null, sides = emptyList(), side = null,
                        rules = emptyList(), maxStayMinutes = null, rulesArePosted = false, oneWay = false,
                        curb = emptyList(), hydrants = null, beforeLimit = false)
                }
            }
            return
        }
        // Sign data can lack one curb altogether, but the car may still be on it.
        val found = segment.sides.map { it.side }
        val sides = (found + found.map { it.opposite }).distinct().sorted()
        _form.update { form ->
            val sameStreet = form.blockStreet == segment.streetName
            val side = form.side?.takeIf { sameStreet && it in sides }
            form.copy(
                fromPin = true,
                blockStreet = segment.streetName,
                segmentId = segment.id,
                sides = sides,
                side = side,
                sidesVerified = segment.sidesVerified,
                // Made-up rules would set reminders for cleaning that may not exist.
                rules = if (segment.rulesArePosted) segment.alternateSide else emptyList(),
                rulesArePosted = segment.rulesArePosted,
                curb = segment.curb,
                beforeLimit = false,
                hydrants = segment.hydrants,
                maxStayMinutes = segment.curb.mapNotNull { it.meterHours }.minOrNull()?.times(60),
                facingReversed = if (side == null) false else form.facingReversed,
                turnedByDriver = side != null && form.turnedByDriver,
            )
        }
    }

    /** On a one-way street, faces the vehicle the way the traffic goes. */
    private suspend fun followTraffic() {
        _form.map { Triple(it.carLocation, it.side, it.segmentId) }
            .distinctUntilChanged()
            .collectLatest { (point, side, segmentId) ->
                if (point == null || side == null) return@collectLatest
                delay(300)
                val travel = TrafficArrows.travelHeadingNear(
                    point,
                    VehicleFacing.heading(side, segmentId, false),
                    traffic.oneWayStreets(point, 60),
                )
                val reversed = VehicleFacing.reversedFor(side, segmentId, travel)
                _form.update {
                    if (it.turnedByDriver) it else it.copy(facingReversed = reversed == true, oneWay = reversed != null)
                }
            }
    }

    private suspend fun prefill() {
        val past = historyArg?.let { sessions.get(it) }
        val segmentId = segmentArg ?: past?.segmentId
        val report = segmentId?.let { streets.report(it) }
        val segment = report?.segment
        val city = streets.city(segment?.cityId ?: past?.cityId ?: settings.current().cityId)
        val zone = ZoneId.of(city.timeZoneId)
        val sides = segment?.sides?.map { it.side }.orEmpty()
        val recommended = segment?.let {
            CurbSchedule.recommendedSide(
                report.estimate.usableSides, it.alternateSide, clock.instant(), zone, streets.suspendedDates(city.id),
            )
        }
        val pastMinutes = past?.let {
            Duration.between(it.startedAt, it.expectedEndAt).toMinutes().toInt()
                .coerceIn(MIN_MINUTES, MAX_MINUTES)
        }
        val current = _form.value
        _form.value = ParkForm(
            // A GPS reading may already be under way.
            fix = current.fix,
            locating = current.locating,
            adjusted = current.adjusted,
            sidesVerified = segment?.sidesVerified ?: true,
            loading = false,
            address = labelArg ?: past?.address?.takeUnless { it.startsWith("Demo street") }
                ?: segment?.displayName.orEmpty(),
            cityId = city.id,
            timeZoneId = city.timeZoneId,
            segmentId = segment?.id,
            zoneId = segment?.publicParking?.zoneId ?: past?.parkingZoneId,
            sides = sides,
            side = past?.side?.takeIf { it in sides } ?: recommended ?: sides.firstOrNull(),
            rules = segment?.alternateSide.orEmpty(),
            rulesArePosted = segment?.rulesArePosted ?: false,
            curb = segment?.curb.orEmpty(),
            hydrants = segment?.hydrants,
            maxStayMinutes = segment?.publicParking?.maxStayMinutes
                ?: segment?.curb?.mapNotNull { it.meterHours }?.minOrNull()?.times(60),
            durationMinutes = pastMinutes ?: 60,
            cost = past?.let { Money.plain(it.costCents) }.orEmpty(),
            spotLocation = past?.location ?: segment?.location,
        )
    }

    private var locateJob: Job? = null

    /** Listens for a few seconds and keeps the most accurate reading. */
    fun locate() {
        locateJob?.cancel()
        locateJob = viewModelScope.launch {
            // Never keep an earlier fix: the car may have moved since.
            _form.update { it.copy(locating = true, fix = null) }
            val fix = location.bestFix(LocationSampling.PARKING_WINDOW_MILLIS) { best ->
                _form.update { it.copy(fix = best) }
            }
            _form.update { it.copy(locating = false, fix = fix) }
            describeCar()
        }
    }

    /** Asked for by the driver, so it replaces a pin placed by hand. */
    fun refreshLocation() {
        _form.update { it.copy(adjusted = null) }
        locate()
    }

    fun adjust(point: GeoPoint) {
        _form.update { it.copy(adjusted = point, error = null) }
        describeAgain()
    }

    private var describeJob: Job? = null

    /** Waits for the pin to rest, and drops an older lookup so it cannot overwrite a newer one. */
    private fun describeAgain() {
        describeJob?.cancel()
        describeJob = viewModelScope.launch {
            delay(DESCRIBE_DELAY_MS)
            describeCar()
        }
    }

    /** Fills in the address from the car's position unless the driver typed one. */
    private suspend fun describeCar() {
        val before = _form.value
        if (before.address.isNotBlank() && !before.addressIsAuto) return
        val point = before.adjusted ?: before.fix?.point ?: return
        val geocoded = geocoding.describe(point)
        val place = traffic.nearestAddress(point, before.side)
        val address = when {
            place != null -> NearAddress.withPlace(place, geocoded)
            else -> geocoded ?: "Parked at %.5f, %.5f".format(point.lat, point.lng)
        }
        _form.update {
            if (it.address.isBlank() || it.addressIsAuto) {
                it.copy(address = address, addressIsAuto = true)
            } else {
                it
            }
        }
    }

    fun setAddress(value: String) = _form.update { it.copy(address = value, addressIsAuto = false) }
    fun setSide(side: StreetSide) {
        _form.update { it.copy(side = side, beforeLimit = false, error = null) }
        // "In front of" and "across from" depend on the side.
        describeAgain()
    }
    fun setCost(value: String) = _form.update { it.copy(cost = value, error = null) }
    fun setUseSpotLocation(use: Boolean) = _form.update { it.copy(useSpotChoice = use, adjusted = null) }
    fun turnAround() =
        _form.update { it.copy(facingReversed = !it.facingReversed, turnedByDriver = true) }
    fun turnAround(session: ParkingSession) {
        viewModelScope.launch { manager.setFacingReversed(session.id, !session.facingReversed) }
    }
    fun setNote(value: String) = _form.update { it.copy(note = value) }
    fun setDuration(minutes: Int) =
        _form.update {
            it.copy(
                durationMinutes = minutes.coerceIn(MIN_MINUTES, MAX_MINUTES),
                durationChosen = true,
                beforeLimit = false,
            )
        }

    fun setBeforeLimit(on: Boolean) = _form.update { it.copy(beforeLimit = on) }

    fun start() {
        val form = _form.value
        val cents = Money.parseCents(form.cost)
        val point = form.carLocation
        val error = when {
            cents == null -> "Enter the cost like 4.50"
            point == null -> "Waiting for your location. Allow location access and try again."
            form.address.isBlank() -> "Enter an address or a note about where you are"
            form.fromPin && form.side == null -> "Choose which side of the street you parked on"
            else -> null
        }
        if (error != null || cents == null || point == null) {
            _form.update { it.copy(error = error) }
            return
        }
        val now: Instant = clock.instant()
        val terms = MoveByRules.terms(form.curb, form.side)
        viewModelScope.launch {
            val leaveBy = if (form.beforeLimit && terms != null) {
                val suspended = streets.suspendedDates(form.cityId)
                val zone = ZoneId.of(form.timeZoneId)
                MoveByRules.leaveBy(MoveByRules.next(terms, now, now, zone, suspended), now)
            } else {
                null
            }
            val id = manager.start(
                ParkingSession(
                    segmentId = form.segmentId,
                    cityId = form.cityId,
                    address = form.address.trim(),
                    location = point,
                    accuracyMeters = form.fix?.accuracyMeters
                        .takeUnless { form.useSpotLocation || form.adjusted != null },
                    side = form.side,
                    parkingZoneId = form.zoneId,
                    timeZoneId = form.timeZoneId,
                    startedAt = now,
                    expectedEndAt = leaveBy ?: now.plus(Duration.ofMinutes(form.durationMinutes.toLong())),
                    timeChosen = form.durationChosen || leaveBy != null,
                    endedAt = null,
                    costCents = cents,
                    note = form.note.trim(),
                    facingReversed = form.facingReversed,
                    cleaningWindows = when {
                        form.side == null -> emptyList()
                        terms != null -> terms.cleaning
                        else -> CurbSchedule.windowsFor(form.rules, form.side)
                    },
                    banWindows = terms?.bans.orEmpty(),
                    timeLimits = terms?.limits.orEmpty(),
                    signsRead = terms != null,
                ),
            )
            if (id == null) {
                _form.update { it.copy(error = "You already have an active session") }
            } else {
                startedHere = true
                _form.update { it.copy(cost = "") }
            }
        }
    }

    fun leaveBy(time: Instant) {
        viewModelScope.launch { manager.leaveBy(time) }
    }

    fun setTemporarySign(time: Instant?) {
        viewModelScope.launch { manager.setTemporarySign(time) }
    }

    fun saveTemporarySignPhoto(sessionId: Long, path: String) {
        viewModelScope.launch { manager.setTemporarySignPhoto(sessionId, path) }
    }

    fun extend(minutes: Int) {
        viewModelScope.launch { manager.extend(minutes) }
    }

    fun saveNote(sessionId: Long, note: String) {
        viewModelScope.launch { manager.setNote(sessionId, note) }
    }

    fun savePhoto(sessionId: Long, path: String) {
        viewModelScope.launch { manager.setPhoto(sessionId, path) }
    }

    /** Returns false if the text isn't a valid amount. */
    fun saveCost(sessionId: Long, text: String): Boolean {
        val cents = Money.parseCents(text) ?: return false
        viewModelScope.launch { manager.setCost(sessionId, cents) }
        return true
    }

    /** Ends the session; an unparsable cost keeps the last saved amount. */
    fun end(costText: String, at: Instant? = null) {
        viewModelScope.launch { manager.end(Money.parseCents(costText), at) }
    }

    fun now(): Instant = clock.instant()

    suspend fun suspendedDates(cityId: String): Set<LocalDate> = streets.suspendedDates(cityId)

    suspend fun shareMessage(session: ParkingSession): String =
        ShareMessage.parked(session, clock.instant(), streets.suspendedDates(session.cityId))

    companion object {
        const val MIN_MINUTES = 15
        const val MAX_MINUTES = 24 * 60
        const val DESCRIBE_DELAY_MS = 400L
    }
}

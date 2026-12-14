package com.curbspot.app.domain

import com.curbspot.app.domain.logic.Approach
import com.curbspot.app.domain.logic.Geo
import com.curbspot.app.domain.logic.LiveMeters
import com.curbspot.app.domain.model.ApproachStage
import com.curbspot.app.domain.model.Destination
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.LocationFix
import com.curbspot.app.domain.model.Trip
import com.curbspot.app.domain.repository.LiveParkingRepository
import com.curbspot.app.domain.repository.LocationRepository
import com.curbspot.app.domain.repository.SessionRepository
import com.curbspot.app.domain.repository.StreetRepository
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull

/** How a trip reaches the driver. */
interface TripAnnouncer {
    fun progress(trip: Trip)
    fun alert(trip: Trip, stage: ApproachStage, parking: String)
}

/** "Heading there": follows the drive to one destination and says when parking is coming up. */
@Singleton
class HeadingTracker @Inject constructor(
    private val location: LocationRepository,
    private val streets: StreetRepository,
    private val sessions: SessionRepository,
    private val clock: Clock,
    private val liveParking: LiveParkingRepository,
) {
    private val state = MutableStateFlow<Trip?>(null)
    val trip = state.asStateFlow()

    fun start(destination: Destination) {
        state.value = Trip(destination, clock.instant())
    }

    fun stop() {
        state.value = null
    }

    private sealed interface Event {
        data class Moved(val fix: LocationFix) : Event
        data object Over : Event
    }

    /**
     * Returns when the trip is over: on arrival, when a spot is saved, when it is stopped or
     * replaced, or after [MAX_TRIP_MILLIS] so that a forgotten trip does not drain the battery.
     */
    suspend fun follow(announcer: TripAnnouncer) {
        val started = state.value ?: return
        var anchor: GeoPoint? = null
        withTimeoutOrNull(MAX_TRIP_MILLIS) {
            merge(
                location.updates().map { Event.Moved(it) },
                // A spot saved since setting off means the drive is over.
                sessions.active.filter { it != null && it.startedAt >= started.startedAt }.map { Event.Over },
                state.filter { !isSame(it, started) }.map { Event.Over },
            ).first { event ->
                if (event !is Event.Moved) return@first true
                val current = state.value?.takeIf { isSame(it, started) } ?: return@first true
                val fix = event.fix
                if ((fix.accuracyMeters ?: 0f) > Approach.WORST_ACCURACY_METERS) return@first false
                val (nextAnchor, heading) = Approach.movement(anchor, fix.point, current.heading)
                anchor = nextAnchor
                val distance = Geo.distanceMeters(fix.point, current.destination.location)
                val moved = current.copy(position = fix.point, heading = heading, distanceMeters = distance)
                val stage = Approach.due(distance, moved.alerted)
                val next = if (stage == null) moved else moved.copy(alerted = moved.alerted + stage)
                if (!state.compareAndSet(current, next)) return@first true
                announcer.progress(next)
                if (stage != null) {
                    val reports = next.destination.segmentIds.mapNotNull { streets.report(it) }
                    val destination = next.destination
                    val live = liveParking.around(destination.cityId, destination.location)
                    // Observed spaces come first; the estimate that follows may be simulated.
                    val parking = listOfNotNull(LiveMeters.announcement(live), Approach.parkingSummary(reports))
                    announcer.alert(next, stage, parking.joinToString(" "))
                }
                stage == ApproachStage.THERE
            }
        }
        // Clear only this trip, not one that has replaced it.
        state.value?.let { if (isSame(it, started)) state.compareAndSet(it, null) }
    }

    private fun isSame(trip: Trip?, other: Trip) =
        trip != null && trip.destination == other.destination && trip.startedAt == other.startedAt

    companion object {
        const val MAX_TRIP_MILLIS = 2 * 60 * 60 * 1000L
    }
}

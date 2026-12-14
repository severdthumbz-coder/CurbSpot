package com.curbspot.app.domain

import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.repository.FavoritesRepository
import com.curbspot.app.domain.repository.GeocodingRepository
import com.curbspot.app.domain.repository.SessionRepository
import com.curbspot.app.domain.repository.StreetRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/**
 * Earlier versions saved "Demo street" as the name of an unsearched block. This gives saved sessions
 * and favorites the real street name. Anything the geocoder cannot name yet is retried next launch.
 */
class PlaceholderNameRepair @Inject constructor(
    private val sessions: SessionRepository,
    private val favorites: FavoritesRepository,
    private val streets: StreetRepository,
    private val geocoding: GeocodingRepository,
    private val manager: ParkingSessionManager,
) {
    suspend fun run() {
        for (session in sessions.all.first().filter { it.address.startsWith(PLACEHOLDER) }) {
            val name = streetName(session.location, session.cityId) ?: continue
            manager.rename(session.id, session.address.replaceFirst(PLACEHOLDER, name))
        }
        for (favorite in favorites.favorites.first().filter { it.label.startsWith(PLACEHOLDER) }) {
            val name = streetName(favorite.location, favorite.cityId) ?: continue
            favorites.add(favorite.copy(label = favorite.label.replaceFirst(PLACEHOLDER, name)))
        }
    }

    private suspend fun streetName(point: GeoPoint, cityId: String): String? =
        geocoding.streetAt(point, streets.city(cityId))?.streetName

    private companion object {
        const val PLACEHOLDER = "Demo street"
    }
}

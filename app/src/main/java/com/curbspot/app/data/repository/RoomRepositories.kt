package com.curbspot.app.data.repository

import com.curbspot.app.data.local.FavoriteDao
import com.curbspot.app.data.local.FavoriteEntity
import com.curbspot.app.data.local.SessionDao
import com.curbspot.app.data.local.SessionEntity
import com.curbspot.app.data.local.VehicleDao
import com.curbspot.app.data.local.VehicleEntity
import com.curbspot.app.domain.logic.CurbSchedule
import com.curbspot.app.domain.logic.MoveByRules
import com.curbspot.app.domain.model.Favorite
import com.curbspot.app.domain.model.GeoPoint
import com.curbspot.app.domain.model.ParkingSession
import com.curbspot.app.domain.model.StreetSide
import com.curbspot.app.domain.model.Vehicle
import com.curbspot.app.domain.repository.FavoritesRepository
import com.curbspot.app.domain.repository.SessionRepository
import com.curbspot.app.domain.repository.VehicleRepository
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomSessionRepository @Inject constructor(private val dao: SessionDao) : SessionRepository {
    override val active: Flow<ParkingSession?> = dao.observeActive().map { it?.toModel() }
    override val all: Flow<List<ParkingSession>> = dao.observeAll().map { rows -> rows.map { it.toModel() } }
    override suspend fun activeNow() = dao.active()?.toModel()
    override suspend fun get(id: Long) = dao.get(id)?.toModel()
    override suspend fun insertIfIdle(session: ParkingSession) = dao.insertIfIdle(session.toEntity())
    override suspend fun update(session: ParkingSession) = dao.update(session.toEntity())
    override suspend fun delete(id: Long) = dao.delete(id)
}

class RoomFavoritesRepository @Inject constructor(private val dao: FavoriteDao) : FavoritesRepository {
    override val favorites: Flow<List<Favorite>> = dao.observeAll().map { rows -> rows.map { it.toModel() } }
    override suspend fun get(id: Long) = dao.get(id)?.toModel()
    override suspend fun add(favorite: Favorite) = dao.insert(favorite.toEntity())
    override suspend fun remove(id: Long) = dao.delete(id)
    override suspend fun markAlerted(id: Long, at: Instant) = dao.markAlerted(id, at.toEpochMilli())
}

class RoomVehicleRepository @Inject constructor(private val dao: VehicleDao) : VehicleRepository {
    override val vehicle: Flow<Vehicle?> = dao.observe().map { row ->
        row?.let { Vehicle(it.vin, it.make, it.model, it.year, it.color, it.plate, it.plateRegion) }
    }

    override suspend fun save(vehicle: Vehicle) = dao.upsert(
        VehicleEntity(
            vin = vehicle.vin,
            make = vehicle.make,
            model = vehicle.model,
            year = vehicle.year,
            color = vehicle.color,
            plate = vehicle.plate,
            plateRegion = vehicle.plateRegion,
        ),
    )

    override suspend fun clear() = dao.clear()
}

private fun SessionEntity.toModel() = ParkingSession(
    id = id,
    segmentId = segmentId,
    cityId = cityId,
    address = address,
    location = GeoPoint(lat, lng),
    accuracyMeters = accuracyMeters,
    side = side?.let(StreetSide::valueOf),
    parkingZoneId = parkingZoneId,
    timeZoneId = timeZoneId,
    startedAt = Instant.ofEpochMilli(startedAt),
    expectedEndAt = Instant.ofEpochMilli(expectedEndAt),
    endedAt = endedAt?.let(Instant::ofEpochMilli),
    costCents = costCents,
    cleaningWindows = CurbSchedule.decode(cleaningWindows),
    expiryNotified = expiryNotified,
    cleaningNotifiedFor = cleaningNotifiedFor?.let(Instant::ofEpochMilli),
    note = note,
    photoPath = photoPath,
    facingReversed = facingReversed,
    banWindows = MoveByRules.decode(curbTerms).first,
    timeLimits = MoveByRules.decode(curbTerms).second,
    signsRead = curbTerms.isNotEmpty(),
    timeChosen = timeChosen,
    tempMoveBy = tempMoveBy?.let(Instant::ofEpochMilli),
    tempSignPhoto = tempSignPhoto,
)

private fun ParkingSession.toEntity() = SessionEntity(
    id = id,
    segmentId = segmentId,
    cityId = cityId,
    address = address,
    lat = location.lat,
    lng = location.lng,
    accuracyMeters = accuracyMeters,
    side = side?.name,
    parkingZoneId = parkingZoneId,
    timeZoneId = timeZoneId,
    startedAt = startedAt.toEpochMilli(),
    expectedEndAt = expectedEndAt.toEpochMilli(),
    endedAt = endedAt?.toEpochMilli(),
    costCents = costCents,
    cleaningWindows = CurbSchedule.encode(cleaningWindows),
    expiryNotified = expiryNotified,
    cleaningNotifiedFor = cleaningNotifiedFor?.toEpochMilli(),
    note = note,
    photoPath = photoPath,
    facingReversed = facingReversed,
    curbTerms = if (signsRead) MoveByRules.encode(banWindows, timeLimits) else "",
    timeChosen = timeChosen,
    tempMoveBy = tempMoveBy?.toEpochMilli(),
    tempSignPhoto = tempSignPhoto,
)

private fun FavoriteEntity.toModel() = Favorite(
    id, segmentId, cityId, label, GeoPoint(lat, lng),
    Instant.ofEpochMilli(createdAt), lastAlertAt?.let(Instant::ofEpochMilli),
)

private fun Favorite.toEntity() = FavoriteEntity(
    id, segmentId, cityId, label, location.lat, location.lng,
    createdAt.toEpochMilli(), lastAlertAt?.toEpochMilli(),
)

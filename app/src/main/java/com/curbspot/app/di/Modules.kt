package com.curbspot.app.di

import com.curbspot.app.data.local.MIGRATION_5_6
import com.curbspot.app.data.local.MIGRATION_4_5
import com.curbspot.app.domain.repository.TrafficDirectionRepository
import com.curbspot.app.data.repository.NycTrafficDirections
import com.curbspot.app.data.local.MIGRATION_2_3
import com.curbspot.app.data.local.MIGRATION_3_4
import android.content.Context
import com.curbspot.app.data.repository.LadotMeters
import com.curbspot.app.domain.repository.LiveParkingRepository
import com.curbspot.app.data.repository.DataStorePlacesRepository
import com.curbspot.app.domain.repository.SavedPlacesRepository
import androidx.room.Room
import com.curbspot.app.background.AlarmReminderScheduler
import com.curbspot.app.background.AppNotifier
import com.curbspot.app.background.PlayGeofenceController
import com.curbspot.app.data.local.AppDatabase
import com.curbspot.app.data.local.FavoriteDao
import com.curbspot.app.data.local.MIGRATION_1_2
import com.curbspot.app.data.local.SessionDao
import com.curbspot.app.data.local.VehicleDao
import com.curbspot.app.data.repository.AndroidGeocodingRepository
import com.curbspot.app.data.repository.DataStoreSettingsRepository
import com.curbspot.app.data.repository.FusedLocationRepository
import com.curbspot.app.data.repository.RoomFavoritesRepository
import com.curbspot.app.data.repository.RoomSessionRepository
import com.curbspot.app.data.repository.RoomVehicleRepository
import com.curbspot.app.data.repository.StreetRepositoryImpl
import com.curbspot.app.data.source.CurbRulesSource
import com.curbspot.app.data.source.OccupancySource
import com.curbspot.app.data.source.RoadAttributesSource
import com.curbspot.app.data.source.StreetGeometrySource
import com.curbspot.app.data.source.StreetWorksSource
import com.curbspot.app.data.repository.NycCurbRules
import com.curbspot.app.data.source.mock.MockGeometrySource
import com.curbspot.app.data.source.mock.MockOccupancySource
import com.curbspot.app.data.source.mock.MockRoadAttributesSource
import com.curbspot.app.data.source.mock.MockStreetWorksSource
import com.curbspot.app.domain.repository.FavoritesRepository
import com.curbspot.app.domain.repository.GeocodingRepository
import com.curbspot.app.domain.repository.GeofenceController
import com.curbspot.app.domain.repository.LocationRepository
import com.curbspot.app.domain.repository.ReminderScheduler
import com.curbspot.app.domain.repository.SessionNotifier
import com.curbspot.app.domain.repository.SessionRepository
import com.curbspot.app.domain.repository.SettingsRepository
import com.curbspot.app.domain.repository.StreetRepository
import com.curbspot.app.domain.repository.VehicleRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton

/** LIVE FEED: replace a Mock* class here with a real implementation. Nothing else changes. */
@Module
@InstallIn(SingletonComponent::class)
abstract class CityDataModule {
    @Binds abstract fun geometry(impl: MockGeometrySource): StreetGeometrySource
    @Binds abstract fun occupancy(impl: MockOccupancySource): OccupancySource
    @Binds abstract fun curbRules(impl: NycCurbRules): CurbRulesSource
    @Binds abstract fun streetWorks(impl: MockStreetWorksSource): StreetWorksSource
    @Binds abstract fun road(impl: MockRoadAttributesSource): RoadAttributesSource
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds abstract fun streets(impl: StreetRepositoryImpl): StreetRepository
    @Binds abstract fun sessions(impl: RoomSessionRepository): SessionRepository
    @Binds abstract fun favorites(impl: RoomFavoritesRepository): FavoritesRepository
    @Binds abstract fun vehicle(impl: RoomVehicleRepository): VehicleRepository
    @Binds abstract fun settings(impl: DataStoreSettingsRepository): SettingsRepository
    @Binds abstract fun geocoding(impl: AndroidGeocodingRepository): GeocodingRepository
    @Binds abstract fun places(impl: DataStorePlacesRepository): SavedPlacesRepository
    @Binds abstract fun traffic(impl: NycTrafficDirections): TrafficDirectionRepository
    @Binds abstract fun liveParking(impl: LadotMeters): LiveParkingRepository
    @Binds abstract fun location(impl: FusedLocationRepository): LocationRepository
    @Binds abstract fun scheduler(impl: AlarmReminderScheduler): ReminderScheduler
    @Binds abstract fun notifier(impl: AppNotifier): SessionNotifier
    @Binds abstract fun geofences(impl: PlayGeofenceController): GeofenceController
}

@Module
@InstallIn(SingletonComponent::class)
object PlatformModule {
    @Provides
    fun clock(): Clock = Clock.systemUTC()

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "curbspot.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
            .build()

    @Provides fun sessionDao(db: AppDatabase): SessionDao = db.sessionDao()
    @Provides fun favoriteDao(db: AppDatabase): FavoriteDao = db.favoriteDao()
    @Provides fun vehicleDao(db: AppDatabase): VehicleDao = db.vehicleDao()
}

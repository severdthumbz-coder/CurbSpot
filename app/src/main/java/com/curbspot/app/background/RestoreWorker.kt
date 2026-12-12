package com.curbspot.app.background

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.curbspot.app.domain.ParkingSessionManager
import com.curbspot.app.domain.repository.FavoritesRepository
import com.curbspot.app.domain.repository.GeofenceController
import com.curbspot.app.domain.repository.SettingsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first

@HiltWorker
class RestoreWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val manager: ParkingSessionManager,
    private val favorites: FavoritesRepository,
    private val settings: SettingsRepository,
    private val geofences: GeofenceController,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        manager.restore()
        geofences.sync(favorites.favorites.first(), settings.current().nearbyAlertsEnabled)
        return Result.success()
    }

    companion object {
        const val NAME = "restore"
    }
}

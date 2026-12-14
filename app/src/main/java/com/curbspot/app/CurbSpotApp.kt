package com.curbspot.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.curbspot.app.background.AppNotifier
import com.curbspot.app.domain.PlaceholderNameRepair
import com.curbspot.app.domain.repository.FavoritesRepository
import com.curbspot.app.domain.repository.GeofenceController
import com.curbspot.app.domain.repository.SettingsRepository
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@HiltAndroidApp
class CurbSpotApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var notifier: AppNotifier
    @Inject lateinit var favorites: FavoritesRepository
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var geofences: GeofenceController
    @Inject lateinit var nameRepair: PlaceholderNameRepair

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        notifier.createChannels()
        scope.launch { nameRepair.run() }
        // Keep geofences matched to the favorites list. Alert timestamps don't affect the fences.
        scope.launch {
            combine(
                favorites.favorites.map { list -> list.map { it.copy(lastAlertAt = null) } },
                settings.settings.map { it.nearbyAlertsEnabled },
            ) { list, enabled -> list to enabled }
                .distinctUntilChanged()
                .collectLatest { (list, enabled) -> geofences.sync(list, enabled) }
        }
    }
}

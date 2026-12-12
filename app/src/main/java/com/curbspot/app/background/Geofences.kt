package com.curbspot.app.background

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.curbspot.app.domain.logic.Geo
import com.curbspot.app.domain.logic.NearbyAlertPolicy
import com.curbspot.app.domain.model.Favorite
import com.curbspot.app.domain.repository.FavoritesRepository
import com.curbspot.app.domain.repository.GeofenceController
import com.curbspot.app.domain.repository.SessionRepository
import com.curbspot.app.domain.repository.SettingsRepository
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.tasks.await

@Singleton
class PlayGeofenceController @Inject constructor(
    @ApplicationContext private val context: Context,
) : GeofenceController {

    private val client by lazy { LocationServices.getGeofencingClient(context) }

    private val pendingIntent: PendingIntent by lazy {
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        PendingIntent.getBroadcast(
            context, 0, Intent(context, GeofenceReceiver::class.java),
            // Play services fills in the event, so the intent has to be mutable.
            PendingIntent.FLAG_UPDATE_CURRENT or mutable,
        )
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun hasPermissions() = granted(Manifest.permission.ACCESS_FINE_LOCATION) &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION))

    @SuppressLint("MissingPermission")
    override suspend fun sync(favorites: List<Favorite>, enabled: Boolean) {
        try {
            client.removeGeofences(pendingIntent).await()
            if (!enabled || favorites.isEmpty() || !hasPermissions()) return
            val fences = favorites.take(MAX_GEOFENCES).map {
                Geofence.Builder()
                    .setRequestId(it.id.toString())
                    .setCircularRegion(it.location.lat, it.location.lng, Geo.ONE_MILE_METERS.toFloat())
                    .setExpirationDuration(Geofence.NEVER_EXPIRE)
                    .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER)
                    .setNotificationResponsiveness(RESPONSIVENESS_MILLIS)
                    .build()
            }
            val request = GeofencingRequest.Builder()
                // No initial trigger: re-registering while already nearby must not alert.
                .setInitialTrigger(0)
                .addGeofences(fences)
                .build()
            client.addGeofences(request, pendingIntent).await()
        } catch (e: Exception) {
            // Typically location services are off. The next app start or reboot retries.
            Log.w("CurbSpot", "Could not update geofences", e)
        }
    }

    private companion object {
        const val MAX_GEOFENCES = 100
        const val RESPONSIVENESS_MILLIS = 60_000
    }
}

@AndroidEntryPoint
class GeofenceReceiver : BroadcastReceiver() {
    @Inject lateinit var favorites: FavoritesRepository
    @Inject lateinit var sessions: SessionRepository
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var notifier: AppNotifier
    @Inject lateinit var clock: Clock

    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError() || event.geofenceTransition != Geofence.GEOFENCE_TRANSITION_ENTER) return
        val ids = event.triggeringGeofences.orEmpty().mapNotNull { it.requestId.toLongOrNull() }
        runAsync {
            if (!settings.current().nearbyAlertsEnabled) return@runAsync
            val active = sessions.activeNow()
            ids.mapNotNull { favorites.get(it) }
                .filter { NearbyAlertPolicy.shouldAlert(it, active, clock.instant()) }
                .forEach {
                    notifier.favoriteNearby(it)
                    favorites.markAlerted(it.id, clock.instant())
                }
        }
    }
}

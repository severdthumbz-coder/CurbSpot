package com.curbspot.app.background

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.curbspot.app.domain.HeadingTracker
import com.curbspot.app.domain.TripAnnouncer
import com.curbspot.app.domain.model.ApproachStage
import com.curbspot.app.domain.model.Trip
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps location running for a trip while the driver uses another app for directions. It is started
 * from a visible screen, so it needs only the while-in-use location permission.
 */
@AndroidEntryPoint
class HeadingService : Service() {
    @Inject lateinit var tracker: HeadingTracker
    @Inject lateinit var notifier: AppNotifier

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) tracker.stop()
        val trip = tracker.trip.value
        try {
            // Android requires this soon after a foreground start, even if there is nothing to do.
            ServiceCompat.startForeground(
                this,
                AppNotifier.TRIP_ID,
                notifier.tripProgress(trip),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
            )
        } catch (e: RuntimeException) {
            // Location permission was withdrawn, or Android refused a start from the background.
            Log.w("CurbSpot", "Could not start following the trip", e)
            tracker.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        job?.cancel()
        job = scope.launch {
            tracker.follow(
                object : TripAnnouncer {
                    override fun progress(trip: Trip) = notifier.updateTrip(trip)
                    override fun alert(trip: Trip, stage: ApproachStage, parking: String) =
                        notifier.approaching(trip, stage, parking)
                },
            )
            // Ignored if a newer start is on its way.
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.curbspot.app.STOP_HEADING"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, HeadingService::class.java))
        }
    }
}

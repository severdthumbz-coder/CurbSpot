package com.curbspot.app.background

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.curbspot.app.MainActivity
import com.curbspot.app.R
import com.curbspot.app.domain.logic.MoveReason
import com.curbspot.app.domain.logic.Approach
import com.curbspot.app.domain.model.ApproachStage
import com.curbspot.app.domain.model.Favorite
import com.curbspot.app.domain.model.Trip
import com.curbspot.app.domain.model.ParkingSession
import com.curbspot.app.domain.repository.SessionNotifier
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) : SessionNotifier {

    private val manager = NotificationManagerCompat.from(context)

    fun createChannels() {
        fun channel(id: String, name: String, importance: Int) =
            NotificationChannelCompat.Builder(id, importance).setName(name).build()
        manager.createNotificationChannelsCompat(
            listOf(
                channel(TIMER, "Parking timer", NotificationManagerCompat.IMPORTANCE_LOW),
                channel(EXPIRY, "Parking time running out", NotificationManagerCompat.IMPORTANCE_HIGH),
                channel(CLEANING, "Move your car reminders", NotificationManagerCompat.IMPORTANCE_HIGH),
                channel(NEARBY, "Favorite spots nearby", NotificationManagerCompat.IMPORTANCE_DEFAULT),
                channel(PROMPT, "Save your spot after driving", NotificationManagerCompat.IMPORTANCE_HIGH),
                channel(TRIP, "Heading to a destination", NotificationManagerCompat.IMPORTANCE_LOW),
                channel(APPROACH, "Parking as you get close", NotificationManagerCompat.IMPORTANCE_HIGH),
            ),
        )
    }

    override fun showOngoing(session: ParkingSession) {
        // The spot is saved, so the question has been answered.
        manager.cancel(TAG_PROMPT, PROMPT_ID)
        post(
            TAG_TIMER, session.id,
            builder(TIMER, "Parked: ${session.address}", "Expected by ${time(session, session.expectedEndAt)}")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                // The system draws the running timer, so no foreground service is needed.
                .setUsesChronometer(true)
                .setWhen(session.startedAt.toEpochMilli())
                .setShowWhen(true),
        )
    }

    override fun expiring(session: ParkingSession) {
        post(
            TAG_EXPIRY, session.id,
            builder(
                EXPIRY,
                "Check your parking time",
                "${session.address}: expected by ${time(session, session.expectedEndAt)}",
            ),
        )
    }

    override fun cleaning(session: ParkingSession, start: Instant, reason: MoveReason) {
        val format = DateTimeFormatter.ofPattern("EEE h:mm a")
        val time = start.atZone(ZoneId.of(session.timeZoneId)).format(format)
        val (title, text) = when (reason) {
            MoveReason.CLEANING -> "Move your car for street cleaning" to "cleaning starts $time"
            MoveReason.BAN -> "Move your car: no parking soon" to "parking is not allowed from $time"
            MoveReason.TIME_LIMIT -> "Move your car: time limit" to "the posted limit runs out $time"
            MoveReason.TEMPORARY -> "Move your car: temporary sign" to "the sign you noted applies from $time"
        }
        post(TAG_CLEANING, session.id, builder(CLEANING, title, "${session.address}: $text"))
    }

    /** Shown when the phone drops the car's Bluetooth connection. */
    fun parkedPrompt() {
        post(
            TAG_PROMPT, PROMPT_ID.toLong(),
            builder(PROMPT, "Parked? Save your spot", "Tap while you're still by the car."),
        )
    }

    fun favoriteNearby(favorite: Favorite) {
        post(
            TAG_NEARBY, favorite.id,
            builder(
                NEARBY,
                "${favorite.label} is within a mile",
                "Start looking for parking now.",
                PARKING_ROUTE_SEGMENT to favorite.segmentId,
            ),
        )
    }

    /** The ongoing notification of a trip; the service needs it to run in the foreground. */
    fun tripProgress(trip: Trip?): Notification {
        val distance = trip?.distanceMeters
        val stop = PendingIntent.getService(
            context,
            0,
            Intent(context, HeadingService::class.java).setAction(HeadingService.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return builder(
            TRIP,
            trip?.let { "Heading to ${it.destination.label}" } ?: "Trip ended",
            distance?.let { "${Approach.distanceText(it)} away in a straight line" } ?: "Finding your position",
            MainActivity.EXTRA_OPEN_SEARCH to "trip",
        )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .addAction(0, "Stop", stop)
            .build()
    }

    @SuppressLint("MissingPermission")
    fun updateTrip(trip: Trip) {
        if (allowed()) manager.notify(TRIP_ID, tripProgress(trip))
    }

    fun approaching(trip: Trip, stage: ApproachStage, parking: String) {
        val title = when (stage) {
            ApproachStage.NEAR -> "Getting close to ${trip.destination.label}"
            ApproachStage.THERE -> "You're at ${trip.destination.label}"
        }
        post(TAG_APPROACH, 1, builder(APPROACH, title, parking, MainActivity.EXTRA_OPEN_SEARCH to "trip"))
    }

    override fun clear(sessionId: Long) {
        listOf(TAG_TIMER, TAG_EXPIRY, TAG_CLEANING).forEach { manager.cancel(it, sessionId.toInt()) }
    }

    private fun time(session: ParkingSession, at: Instant): String =
        at.atZone(ZoneId.of(session.timeZoneId)).format(DateTimeFormatter.ofPattern("h:mm a"))

    private fun builder(
        channel: String,
        title: String,
        text: String,
        extra: Pair<String, String?>? = null,
    ): NotificationCompat.Builder {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (extra == null) {
            intent.putExtra(MainActivity.EXTRA_OPEN_PARKING, true)
        } else {
            intent.putExtra(extra.first, extra.second)
        }
        val tap = PendingIntent.getActivity(
            context,
            (channel + extra?.second).hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_parking)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap)
            .setAutoCancel(channel != TIMER)
    }

    @SuppressLint("MissingPermission")
    private fun post(tag: String, id: Long, builder: NotificationCompat.Builder) {
        if (allowed()) manager.notify(tag, id.toInt(), builder.build())
    }

    private fun allowed() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

    companion object {
        const val PARKING_ROUTE_SEGMENT = "open_segment"
        const val TRIP_ID = 2
        private const val TRIP = "heading_trip"
        private const val APPROACH = "heading_approach"
        private const val TAG_APPROACH = "approach"
        private const val TIMER = "parking_timer"
        private const val EXPIRY = "parking_expiry"
        private const val CLEANING = "street_cleaning"
        private const val NEARBY = "favorites_nearby"
        private const val PROMPT = "parking_prompt"
        private const val TAG_PROMPT = "prompt"
        private const val PROMPT_ID = 1
        private const val TAG_TIMER = "timer"
        private const val TAG_EXPIRY = "expiry"
        private const val TAG_CLEANING = "cleaning"
        private const val TAG_NEARBY = "nearby"
    }
}

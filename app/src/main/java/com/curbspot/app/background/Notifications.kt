package com.curbspot.app.background

import android.Manifest
import android.annotation.SuppressLint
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
import com.curbspot.app.domain.model.Favorite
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
                channel(CLEANING, "Street cleaning reminders", NotificationManagerCompat.IMPORTANCE_HIGH),
                channel(NEARBY, "Favorite spots nearby", NotificationManagerCompat.IMPORTANCE_DEFAULT),
                channel(PROMPT, "Save your spot after driving", NotificationManagerCompat.IMPORTANCE_HIGH),
            ),
        )
    }

    override fun showOngoing(session: ParkingSession) {
        // The spot is saved, so the question has been answered.
        manager.cancel(TAG_PROMPT, PROMPT_ID)
        post(
            TAG_TIMER, session.id,
            builder(TIMER, "Parked: ${session.address}", "Expected until ${time(session, session.expectedEndAt)}")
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
                "${session.address}: expected end ${time(session, session.expectedEndAt)}",
            ),
        )
    }

    override fun cleaning(session: ParkingSession, cleaningStart: Instant) {
        val format = DateTimeFormatter.ofPattern("EEE h:mm a")
        val start = cleaningStart.atZone(ZoneId.of(session.timeZoneId)).format(format)
        post(
            TAG_CLEANING, session.id,
            builder(CLEANING, "Move your car for street cleaning", "${session.address}: cleaning starts $start"),
        )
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
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (allowed) manager.notify(tag, id.toInt(), builder.build())
    }

    companion object {
        const val PARKING_ROUTE_SEGMENT = "open_segment"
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

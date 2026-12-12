package com.curbspot.app.background

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.curbspot.app.domain.ParkingSessionManager
import com.curbspot.app.domain.repository.ReminderScheduler
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@Singleton
class AlarmReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : ReminderScheduler {

    private val alarms = context.getSystemService(AlarmManager::class.java)

    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    override fun scheduleExpiry(sessionId: Long, at: Instant) =
        set(at, pendingIntent(ACTION_EXPIRY, sessionId, null))

    override fun scheduleCleaning(sessionId: Long, at: Instant, cleaningStart: Instant) =
        set(at, pendingIntent(ACTION_CLEANING, sessionId, cleaningStart))

    override fun cancel(sessionId: Long) {
        alarms.cancel(pendingIntent(ACTION_EXPIRY, sessionId, null))
        alarms.cancel(pendingIntent(ACTION_CLEANING, sessionId, null))
    }

    private fun set(at: Instant, operation: PendingIntent) {
        val millis = at.toEpochMilli()
        if (canScheduleExact()) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
                return
            } catch (e: SecurityException) {
                // Permission revoked between the check and the call: fall through to inexact.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
    }

    private fun pendingIntent(action: String, sessionId: Long, cleaningStart: Instant?): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java)
            .setAction(action)
            // Distinct data keeps each session's alarms from replacing one another.
            .setData(Uri.parse("curbspot://session/$sessionId"))
            .putExtra(EXTRA_SESSION, sessionId)
        cleaningStart?.let { intent.putExtra(EXTRA_CLEANING_START, it.toEpochMilli()) }
        return PendingIntent.getBroadcast(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val ACTION_EXPIRY = "com.curbspot.app.EXPIRY"
        const val ACTION_CLEANING = "com.curbspot.app.CLEANING"
        const val EXTRA_SESSION = "session"
        const val EXTRA_CLEANING_START = "cleaning_start"
    }
}

internal fun BroadcastReceiver.runAsync(block: suspend () -> Unit) {
    val pending = goAsync()
    CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
        try {
            block()
        } finally {
            pending.finish()
        }
    }
}

@AndroidEntryPoint
class AlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var manager: ParkingSessionManager

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(AlarmReminderScheduler.EXTRA_SESSION, -1)
        val cleaningStart = intent.getLongExtra(AlarmReminderScheduler.EXTRA_CLEANING_START, -1)
        runAsync {
            when (intent.action) {
                AlarmReminderScheduler.ACTION_EXPIRY -> manager.onExpiryAlarm(id)
                AlarmReminderScheduler.ACTION_CLEANING ->
                    manager.onCleaningAlarm(id, Instant.ofEpochMilli(cleaningStart))
            }
        }
    }
}

/** Alarms and geofences are lost on reboot; hand the rebuild to WorkManager. */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            RestoreWorker.NAME,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<RestoreWorker>().build(),
        )
    }
}

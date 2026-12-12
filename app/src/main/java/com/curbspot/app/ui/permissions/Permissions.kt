package com.curbspot.app.ui.permissions

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.curbspot.app.ui.components.Section

data class PermissionStatus(
    val location: Boolean,
    val preciseLocation: Boolean,
    val backgroundLocation: Boolean,
    val notifications: Boolean,
    val exactAlarms: Boolean,
)

private fun granted(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun read(context: Context): PermissionStatus {
    val fine = granted(context, Manifest.permission.ACCESS_FINE_LOCATION)
    val location = fine || granted(context, Manifest.permission.ACCESS_COARSE_LOCATION)
    return PermissionStatus(
        location = location,
        preciseLocation = fine,
        backgroundLocation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        } else {
            location
        },
        notifications = NotificationManagerCompat.from(context).areNotificationsEnabled(),
        exactAlarms = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
    )
}

/** Re-read on every resume, because most of these are changed in system settings. */
@Composable
fun rememberPermissionStatus(): Pair<PermissionStatus, () -> Unit> {
    val context = LocalContext.current
    var status by remember { mutableStateOf(read(context)) }
    val refresh = { status = read(context) }
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose {}
    }
    return status to refresh
}

private fun openSettings(context: Context, action: String) {
    context.startActivity(Intent(action, Uri.parse("package:${context.packageName}")))
}

/** Returns a function that asks for precise (and coarse) location. */
@Composable
fun rememberLocationRequest(onResult: (Boolean) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        onResult(result.values.any { it })
    }
    return {
        launcher.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
        )
    }
}

/**
 * Returns a function that obtains permission to post notifications, then calls [onDone] whatever the
 * answer. Falls back to system settings once Android stops showing the dialog.
 */
@Composable
fun rememberNotificationRequest(onDone: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onDone() }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !granted(context, Manifest.permission.POST_NOTIFICATIONS)
        ) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onDone()
        }
    }
}

@Composable
fun NotificationPermissionCard(status: PermissionStatus, refresh: () -> Unit) {
    if (status.notifications) return
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(false) }
    val request = rememberNotificationRequest {
        asked = true
        refresh()
    }
    Section("Notifications are off") {
        Text("Parking and street-cleaning reminders can't reach you.")
        Button(onClick = {
            if (asked || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                )
            } else {
                request()
            }
        }) { Text("Allow notifications") }
    }
}

@Composable
fun ExactAlarmCard(status: PermissionStatus) {
    if (status.exactAlarms) return
    val context = LocalContext.current
    Section("Reminders may arrive late") {
        Text("Allow \"Alarms & reminders\" so warnings fire on time.")
        OutlinedButton(onClick = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                openSettings(context, Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
            }
        }) { Text("Open setting") }
    }
}

/**
 * Staged flow for the one-mile alert: foreground location first, then an in-app disclosure, then
 * background location (which Android 11+ grants from a settings page).
 */
@Composable
fun NearbyAlertPermissionCard(status: PermissionStatus, refresh: () -> Unit) {
    if (status.preciseLocation && status.backgroundLocation) return
    val context = LocalContext.current
    var disclose by rememberSaveable { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val foreground = rememberLocationRequest { ok ->
        denied = !ok
        refresh()
    }
    val background = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        denied = !ok
        refresh()
    }

    Section("One-mile alerts are not set up") {
        Text(
            if (!status.preciseLocation) {
                "Step 1 of 2: allow precise location."
            } else {
                "Step 2 of 2: choose \"Allow all the time\" for location."
            },
        )
        Button(onClick = {
            if (!status.preciseLocation) foreground() else disclose = true
        }) { Text("Continue") }
        if (denied) {
            OutlinedButton(onClick = { openSettings(context, Settings.ACTION_APPLICATION_DETAILS_SETTINGS) }) {
                Text("Open app settings")
            }
        }
    }

    if (disclose) {
        AlertDialog(
            onDismissRequest = { disclose = false },
            title = { Text("Location in the background") },
            text = {
                Text(
                    "CurbSpot uses your location to alert you when you come within one mile of a saved " +
                        "favorite, even when the app is closed or not in use. Your location stays on this device.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    disclose = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        background.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    }
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { disclose = false }) { Text("Not now") } },
        )
    }
}

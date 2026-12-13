package com.curbspot.app.ui.settings

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.curbspot.app.domain.model.AppSettings
import com.curbspot.app.ui.components.Section

private fun canReadDevices(context: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
    PackageManager.PERMISSION_GRANTED

/** Address to name for every paired device. */
@SuppressLint("MissingPermission")
private fun pairedDevices(context: Context): List<Pair<String, String>> = try {
    context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
        .map { it.address to (it.name ?: it.address) }
        .sortedBy { it.second.lowercase() }
} catch (e: SecurityException) {
    emptyList()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CarBluetoothSection(settings: AppSettings, onPick: (String?, String?) -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(canReadDevices(context)) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
    }
    Section("Ask to save my spot when I leave the car") {
        Text("Choose your car's Bluetooth. You'll get a notification when the phone disconnects from it.")
        if (!granted) {
            OutlinedButton(onClick = { request.launch(Manifest.permission.BLUETOOTH_CONNECT) }) {
                Text("Allow nearby devices")
            }
        } else {
            val devices = remember { pairedDevices(context) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.carDeviceAddress == null,
                    onClick = { onPick(null, null) },
                    label = { Text("Off") },
                )
                devices.forEach { (address, name) ->
                    FilterChip(
                        selected = settings.carDeviceAddress == address,
                        onClick = { onPick(address, name) },
                        label = { Text(name) },
                    )
                }
            }
            if (devices.isEmpty()) Text("No paired devices. Pair your car in the phone's Bluetooth settings.")
        }
    }
}

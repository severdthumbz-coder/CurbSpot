package com.curbspot.app.background

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.IntentCompat
import com.curbspot.app.domain.repository.SessionRepository
import com.curbspot.app.domain.repository.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Losing the car's Bluetooth usually means the driver just switched off and parked. */
@AndroidEntryPoint
class CarBluetoothReceiver : BroadcastReceiver() {
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var sessions: SessionRepository
    @Inject lateinit var notifier: AppNotifier

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_DISCONNECTED) return
        val device = IntentCompat.getParcelableExtra(
            intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java,
        ) ?: return
        runAsync {
            if (device.address == settings.current().carDeviceAddress && sessions.activeNow() == null) {
                notifier.parkedPrompt()
            }
        }
    }
}

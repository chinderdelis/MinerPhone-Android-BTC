package com.minerphone.original.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.minerphone.original.config.SettingsRepository

/** Restarts mining after a reboot if it was running and the user asked for it. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) {
            return
        }
        val settings = SettingsRepository(context).load()
        if (settings.startOnBoot && ServiceState.wasMining(context)) {
            ContextCompat.startForegroundService(
                context,
                MiningService.startIntent(context, settings)
            )
        }
    }
}

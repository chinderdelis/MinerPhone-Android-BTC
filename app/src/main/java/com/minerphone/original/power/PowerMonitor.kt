package com.minerphone.original.power

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.minerphone.original.core.power.BatteryCurrent
import com.minerphone.original.core.power.PowerSample

class PowerMonitor(
    private val context: Context
) {
    private val preferences =
        context.getSharedPreferences("power-calibration", Context.MODE_PRIVATE)
    private val current = BatteryCurrent(preferences.getBoolean(KEY_INVERTED, false))

    fun sample(): PowerSample {
        val intent = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager

        val plugged = (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) {
            level * 100 / scale
        } else {
            null
        }

        val currentMicroAmps = batteryManager.getIntProperty(
            BatteryManager.BATTERY_PROPERTY_CURRENT_NOW
        )
        val wasInverted = current.inverted
        val currentMa = current.milliAmps(currentMicroAmps, plugged)
        if (current.inverted != wasInverted) {
            preferences.edit().putBoolean(KEY_INVERTED, current.inverted).apply()
        }

        val voltageV = intent
            ?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, Int.MIN_VALUE)
            ?.takeIf { it != Int.MIN_VALUE }
            ?.div(1_000.0)

        return PowerSample(
            plugged = plugged,
            batteryPercent = percent,
            currentMa = currentMa,
            voltageV = voltageV
        )
    }

    private companion object {
        const val KEY_INVERTED = "currentInverted"
    }
}

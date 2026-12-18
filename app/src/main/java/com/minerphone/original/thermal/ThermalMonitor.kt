package com.minerphone.original.thermal

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.minerphone.original.core.thermal.ThermalSample
import com.minerphone.original.core.thermal.ThermalStatus
import java.io.File

class ThermalMonitor(
    private val context: Context
) {
    fun sample(): ThermalSample = ThermalSample(
        cpuTempC = readCpuTemperature(),
        batteryTempC = readBatteryTemperature(),
        thermalStatus = readThermalStatus()
    )

    private fun readBatteryTemperature(): Double? {
        val intent = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        ) ?: return null

        val tenths = intent.getIntExtra(
            BatteryManager.EXTRA_TEMPERATURE,
            Int.MIN_VALUE
        )
        if (tenths == Int.MIN_VALUE) {
            return null
        }
        return tenths / 10.0
    }

    private fun readCpuTemperature(): Double? {
        return cpuTempFiles.mapNotNull(::readTemperature).maxOrNull()
    }

    private fun readTemperature(file: File): Double? {
        return try {
            val raw = file.readText().trim().toDoubleOrNull() ?: return null
            val value = if (raw > 1_000.0) raw / 1_000.0 else raw
            value.takeIf { it in 1.0..150.0 }
        } catch (_: Exception) {
            null
        }
    }

    private fun readThermalStatus(): ThermalStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return ThermalStatus.UNKNOWN
        }

        val manager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return when (manager.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> ThermalStatus.NONE
            PowerManager.THERMAL_STATUS_LIGHT -> ThermalStatus.LIGHT
            PowerManager.THERMAL_STATUS_MODERATE -> ThermalStatus.MODERATE
            PowerManager.THERMAL_STATUS_SEVERE -> ThermalStatus.SEVERE
            PowerManager.THERMAL_STATUS_CRITICAL -> ThermalStatus.CRITICAL
            PowerManager.THERMAL_STATUS_SHUTDOWN -> ThermalStatus.SHUTDOWN
            else -> ThermalStatus.UNKNOWN
        }
    }

    private val cpuTempFiles: List<File> by lazy {
        thermalZones().mapNotNull { zone ->
            val type = try {
                File(zone, "type").readText().trim().lowercase()
            } catch (_: Exception) {
                return@mapNotNull null
            }

            if (type.contains("cpu") ||
                type.contains("soc") ||
                type.contains("tsens")
            ) {
                File(zone, "temp")
            } else {
                null
            }
        }
    }

    private fun thermalZones(): List<File> {
        val root = File("/sys/class/thermal")
        return root.listFiles { file ->
            file.isDirectory && file.name.startsWith("thermal_zone")
        }?.toList().orEmpty()
    }
}

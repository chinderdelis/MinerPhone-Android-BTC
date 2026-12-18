package com.minerphone.original.device

import java.io.File

data class CpuFrequencySample(
    val currentHz: Long?,
    val maxHz: Long?
)

class CpuFrequencyMonitor(
    private val cpuRoot: File = File("/sys/devices/system/cpu")
) {
    fun sample(): CpuFrequencySample? {
        val cpuDirectories = cpuRoot.listFiles { file ->
            file.isDirectory && CPU_NAME.matches(file.name)
        }?.toList().orEmpty()

        var currentHz: Long? = null
        var maxHz: Long? = null

        for (cpu in cpuDirectories) {
            val cpufreq = File(cpu, "cpufreq")
            val current = readLong(File(cpufreq, "scaling_cur_freq"))
            val max = readLong(File(cpufreq, "cpuinfo_max_freq"))
                ?: readLong(File(cpufreq, "scaling_max_freq"))

            if (current != null && (currentHz == null || current > currentHz)) {
                currentHz = current
            }
            if (max != null && (maxHz == null || max > maxHz)) {
                maxHz = max
            }
        }

        if (currentHz == null && maxHz == null) {
            return null
        }
        return CpuFrequencySample(currentHz = currentHz, maxHz = maxHz)
    }

    private fun readLong(file: File): Long? {
        return try {
            if (!file.isFile) {
                return null
            }
            file.readText().trim().toLongOrNull()?.takeIf { it > 0L }
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        val CPU_NAME = Regex("cpu\\d+")
    }
}

package com.minerphone.original.core.thermal

enum class ThermalStatus {
    UNKNOWN,
    NONE,
    LIGHT,
    MODERATE,
    SEVERE,
    CRITICAL,
    SHUTDOWN
}

data class ThermalSample(
    val cpuTempC: Double?,
    val batteryTempC: Double?,
    val thermalStatus: ThermalStatus = ThermalStatus.UNKNOWN
)

data class ThermalState(
    val paused: Boolean = false,
    val pauseStartedAtMillis: Long = 0L,
    val throttleUntilMillis: Long = 0L,
    val currentWorkers: Int
)

data class ThermalConfig(
    val cpuThrottleC: Double = 82.0,
    val cpuPauseC: Double = 85.0,
    val cpuRestoreC: Double = 75.0,
    val batteryModerateC: Double = 44.0,
    val batterySevereC: Double = 46.0,
    val batteryStopC: Double = 54.0,
    val throttleCooldownMillis: Long = 60_000L,
    val pauseCooldownMillis: Long = 300_000L,
    val throttleStep: Int = 2,
    val minWorkers: Int = 1
)

sealed interface ThermalAction {
    data object None : ThermalAction

    data class Throttle(
        val workers: Int,
        val cooldownUntilMillis: Long
    ) : ThermalAction

    data object Pause : ThermalAction

    data class Resume(val workers: Int) : ThermalAction

    data class Restore(val workers: Int) : ThermalAction
}

class ThermalPolicy(
    private val config: ThermalConfig = ThermalConfig(),
    private val maxWorkers: Int
) {
    val pauseCooldownMillis: Long
        get() = config.pauseCooldownMillis

    init {
        require(maxWorkers >= config.minWorkers) {
            "maxWorkers must be at least minWorkers"
        }
        require(config.throttleStep > 0) { "throttleStep must be positive" }
        require(config.throttleCooldownMillis >= 0) {
            "throttleCooldownMillis must be non-negative"
        }
        require(config.pauseCooldownMillis >= 0) {
            "pauseCooldownMillis must be non-negative"
        }
    }

    fun evaluate(
        sample: ThermalSample,
        state: ThermalState,
        nowMillis: Long
    ): ThermalAction {
        if (state.paused) {
            return if (canResume(sample, state, nowMillis)) {
                ThermalAction.Resume(maxWorkers)
            } else {
                ThermalAction.None
            }
        }

        if (mustPause(sample)) {
            return ThermalAction.Pause
        }

        if (mustThrottle(sample) &&
            state.currentWorkers > config.minWorkers &&
            nowMillis >= state.throttleUntilMillis
        ) {
            val workers = (state.currentWorkers - config.throttleStep)
                .coerceAtLeast(config.minWorkers)
            if (workers < state.currentWorkers) {
                return ThermalAction.Throttle(
                    workers = workers,
                    cooldownUntilMillis = nowMillis + config.throttleCooldownMillis
                )
            }
        }

        if (state.currentWorkers < maxWorkers &&
            nowMillis >= state.throttleUntilMillis &&
            canRestore(sample)
        ) {
            return ThermalAction.Restore(maxWorkers)
        }

        return ThermalAction.None
    }

    private fun mustPause(sample: ThermalSample): Boolean {
        val cpu = sample.cpuTempC
        val battery = sample.batteryTempC

        return (cpu != null && cpu >= config.cpuPauseC) ||
            (battery != null && battery >= config.batterySevereC) ||
            sample.thermalStatus >= ThermalStatus.SEVERE
    }

    private fun mustThrottle(sample: ThermalSample): Boolean {
        val cpu = sample.cpuTempC
        val battery = sample.batteryTempC

        return (cpu != null && cpu >= config.cpuThrottleC) ||
            (battery != null && battery >= config.batteryModerateC) ||
            sample.thermalStatus >= ThermalStatus.MODERATE
    }

    private fun canResume(
        sample: ThermalSample,
        state: ThermalState,
        nowMillis: Long
    ): Boolean {
        if (nowMillis - state.pauseStartedAtMillis < config.pauseCooldownMillis) {
            return false
        }

        val cpu = sample.cpuTempC
        val battery = sample.batteryTempC

        return (cpu == null || cpu <= config.cpuRestoreC) &&
            (battery == null || battery <= config.batteryModerateC) &&
            sample.thermalStatus <= ThermalStatus.LIGHT
    }

    private fun canRestore(sample: ThermalSample): Boolean {
        val cpu = sample.cpuTempC
        val battery = sample.batteryTempC

        return (cpu == null || cpu <= config.cpuRestoreC) &&
            (battery == null || battery <= config.batteryModerateC) &&
            sample.thermalStatus <= ThermalStatus.LIGHT
    }
}

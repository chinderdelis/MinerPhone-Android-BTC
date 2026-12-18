package com.minerphone.original.core.power

data class PowerSample(
    val plugged: Boolean,
    val batteryPercent: Int?,
    val currentMa: Double?,
    val voltageV: Double?
)

data class PowerGuardConfig(
    val weakChargeCurrentMa: Double = -300.0,
    val pauseDischargeCurrentMa: Double = -700.0,
    val minimumVoltageV: Double = 3.5,
    val throttleStep: Int = 2,
    val minWorkers: Int = 1,
    val unpluggedPausePercent: Int = 15,
    val unpluggedResumePercent: Int = 20
)

sealed interface PowerAction {
    data object None : PowerAction

    data class Throttle(val workers: Int) : PowerAction

    data object Pause : PowerAction

    data class Restore(val workers: Int) : PowerAction
}

class PowerGuard(
    private val config: PowerGuardConfig = PowerGuardConfig(),
    private val maxWorkers: Int
) {
    init {
        require(maxWorkers >= config.minWorkers) {
            "maxWorkers must be at least minWorkers"
        }
        require(config.throttleStep > 0) { "throttleStep must be positive" }
    }

    fun evaluate(sample: PowerSample, currentWorkers: Int): PowerAction {
        if (!sample.plugged) {
            val percent = sample.batteryPercent
            if (percent != null && percent <= config.unpluggedPausePercent) {
                return PowerAction.Pause
            }
            return if (currentWorkers < maxWorkers) {
                PowerAction.Restore(maxWorkers)
            } else {
                PowerAction.None
            }
        }

        val current = sample.currentMa
        val voltage = sample.voltageV

        if ((current != null && current <= config.pauseDischargeCurrentMa) ||
            (voltage != null && voltage < config.minimumVoltageV)
        ) {
            return PowerAction.Pause
        }

        if (current != null &&
            current <= config.weakChargeCurrentMa &&
            currentWorkers > config.minWorkers
        ) {
            return PowerAction.Throttle(
                (currentWorkers - config.throttleStep)
                    .coerceAtLeast(config.minWorkers)
            )
        }

        if (currentWorkers < maxWorkers && canResume(sample)) {
            return PowerAction.Restore(maxWorkers)
        }

        return PowerAction.None
    }

    fun canResume(sample: PowerSample): Boolean {
        if (!sample.plugged) {
            val percent = sample.batteryPercent
            return percent == null || percent >= config.unpluggedResumePercent
        }

        val current = sample.currentMa
        val voltage = sample.voltageV

        return (current == null || current > config.weakChargeCurrentMa) &&
            (voltage == null || voltage >= config.minimumVoltageV)
    }
}

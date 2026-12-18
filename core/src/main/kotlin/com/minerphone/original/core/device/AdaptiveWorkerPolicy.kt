package com.minerphone.original.core.device

import com.minerphone.original.core.thermal.ThermalStatus

data class AdaptiveSample(
    val timestampMillis: Long,
    val cpuTempC: Double?,
    val cpuFrequencyHz: Long?,
    val cpuMaxFrequencyHz: Long?,
    val thermalStatus: ThermalStatus = ThermalStatus.UNKNOWN
)

data class AdaptiveState(
    val workers: Int,
    val minWorkers: Int,
    val maxWorkers: Int,
    val stableSinceMillis: Long? = null,
    val lastChangeAtMillis: Long = 0L,
    val previousTempC: Double? = null,
    val previousTimestampMillis: Long? = null
)

sealed interface AdaptiveWorkerAction {
    data object None : AdaptiveWorkerAction

    data class SetWorkers(val workers: Int) : AdaptiveWorkerAction
}

data class AdaptiveDecision(
    val action: AdaptiveWorkerAction,
    val state: AdaptiveState
)

data class AdaptiveWorkerConfig(
    val reduceTempC: Double = 79.0,
    val increaseTempC: Double = 70.0,
    val slopeTempC: Double = 75.0,
    val lowFrequencyRatio: Double = 0.80,
    val highFrequencyRatio: Double = 0.95,
    val maxRiseCPerMinute: Double = 1.0,
    val minStableMillis: Long = 180_000L,
    val changeCooldownMillis: Long = 60_000L,
    val step: Int = 1
)

class AdaptiveWorkerPolicy(
    private val config: AdaptiveWorkerConfig = AdaptiveWorkerConfig(),
    private val minWorkers: Int,
    private val maxWorkers: Int
) {
    init {
        require(minWorkers > 0) { "minWorkers must be positive" }
        require(maxWorkers >= minWorkers) {
            "maxWorkers must be at least minWorkers"
        }
        require(config.step > 0) { "step must be positive" }
        require(config.minStableMillis >= 0) {
            "minStableMillis must be non-negative"
        }
        require(config.changeCooldownMillis >= 0) {
            "changeCooldownMillis must be non-negative"
        }
    }

    val minimumWorkers: Int
        get() = minWorkers

    val maximumWorkers: Int
        get() = maxWorkers

    fun initialWorkers(): Int = minWorkers

    fun evaluate(sample: AdaptiveSample, state: AdaptiveState): AdaptiveDecision {
        val next = state.copy(
            previousTempC = sample.cpuTempC,
            previousTimestampMillis = sample.timestampMillis
        )

        val frequencyRatio = frequencyRatio(sample)
        val hasSignal = sample.cpuTempC != null ||
            frequencyRatio != null ||
            sample.thermalStatus != ThermalStatus.UNKNOWN

        if (!hasSignal) {
            return AdaptiveDecision(
                AdaptiveWorkerAction.None,
                next.copy(stableSinceMillis = null)
            )
        }

        val temperature = sample.cpuTempC
        val slope = temperatureSlope(sample, state)
        val tooHot = (temperature != null &&
            temperature >= config.reduceTempC) ||
            sample.thermalStatus >= ThermalStatus.MODERATE ||
            (frequencyRatio != null &&
                frequencyRatio < config.lowFrequencyRatio &&
                (temperature == null || temperature >= config.slopeTempC)) ||
            (slope != null &&
                slope >= config.maxRiseCPerMinute &&
                temperature != null &&
                temperature >= config.slopeTempC)

        if (tooHot) {
            if (state.workers > state.minWorkers &&
                cooldownElapsed(sample.timestampMillis, state.lastChangeAtMillis)
            ) {
                val workers = (state.workers - config.step)
                    .coerceAtLeast(state.minWorkers)
                return AdaptiveDecision(
                    action = AdaptiveWorkerAction.SetWorkers(workers),
                    state = next.copy(
                        workers = workers,
                        lastChangeAtMillis = sample.timestampMillis,
                        stableSinceMillis = null
                    )
                )
            }
            return AdaptiveDecision(
                AdaptiveWorkerAction.None,
                next.copy(stableSinceMillis = null)
            )
        }

        val coolEnough = (temperature == null ||
            temperature <= config.increaseTempC) &&
            sample.thermalStatus <= ThermalStatus.LIGHT &&
            (frequencyRatio == null ||
                frequencyRatio >= config.highFrequencyRatio)

        if (!coolEnough || state.workers >= state.maxWorkers) {
            return AdaptiveDecision(
                AdaptiveWorkerAction.None,
                next.copy(stableSinceMillis = null)
            )
        }

        val stableSince = state.stableSinceMillis ?: sample.timestampMillis
        val stableFor = sample.timestampMillis - stableSince
        if (stableFor >= config.minStableMillis &&
            cooldownElapsed(sample.timestampMillis, state.lastChangeAtMillis)
        ) {
            val workers = (state.workers + config.step)
                .coerceAtMost(state.maxWorkers)
            return AdaptiveDecision(
                action = AdaptiveWorkerAction.SetWorkers(workers),
                state = next.copy(
                    workers = workers,
                    lastChangeAtMillis = sample.timestampMillis,
                    stableSinceMillis = null
                )
            )
        }

        return AdaptiveDecision(
            AdaptiveWorkerAction.None,
            next.copy(stableSinceMillis = stableSince)
        )
    }

    private fun frequencyRatio(sample: AdaptiveSample): Double? {
        val current = sample.cpuFrequencyHz ?: return null
        val max = sample.cpuMaxFrequencyHz ?: return null
        if (current <= 0 || max <= 0) {
            return null
        }
        return (current.toDouble() / max.toDouble()).coerceIn(0.0, 1.5)
    }

    private fun temperatureSlope(
        sample: AdaptiveSample,
        state: AdaptiveState
    ): Double? {
        val previousTemp = state.previousTempC ?: return null
        val previousAt = state.previousTimestampMillis ?: return null
        val currentTemp = sample.cpuTempC ?: return null
        val elapsedMillis = sample.timestampMillis - previousAt
        if (elapsedMillis <= 0L) {
            return null
        }
        return (currentTemp - previousTemp) * 60_000.0 / elapsedMillis
    }

    private fun cooldownElapsed(nowMillis: Long, lastChangeAtMillis: Long): Boolean =
        lastChangeAtMillis == 0L ||
            nowMillis - lastChangeAtMillis >= config.changeCooldownMillis
}

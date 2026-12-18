package com.minerphone.original.core.device

import com.minerphone.original.core.thermal.ThermalStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveWorkerPolicyTest {
    private val policy = AdaptiveWorkerPolicy(
        minWorkers = 6,
        maxWorkers = 8
    )

    @Test
    fun hotTemperatureReducesWorkers() {
        val state = state(workers = 7)
        val decision = policy.evaluate(
            sample = sample(timestamp = 1_000L, cpuTempC = 80.0),
            state = state
        )

        assertEquals(
            AdaptiveWorkerAction.SetWorkers(6),
            decision.action
        )
        assertEquals(6, decision.state.workers)
    }

    @Test
    fun lowCpuFrequencyReducesWorkers() {
        val state = state(workers = 7)
        val decision = policy.evaluate(
            sample = sample(
                timestamp = 1_000L,
                cpuTempC = 76.0,
                cpuFrequencyHz = 500_000L,
                cpuMaxFrequencyHz = 1_000_000L
            ),
            state = state
        )

        assertEquals(AdaptiveWorkerAction.SetWorkers(6), decision.action)
    }

    @Test
    fun lowCpuFrequencyOnACoolChipKeepsWorkers() {
        val decision = policy.evaluate(
            sample = sample(
                timestamp = 1_000L,
                cpuTempC = 65.0,
                cpuFrequencyHz = 500_000L,
                cpuMaxFrequencyHz = 1_000_000L
            ),
            state = state(workers = 7)
        )

        assertEquals(AdaptiveWorkerAction.None, decision.action)
    }

    @Test
    fun risingTemperatureReducesWorkers() {
        val state = state(
            workers = 7,
            previousTempC = 75.0,
            previousTimestampMillis = 0L
        )
        val decision = policy.evaluate(
            sample = sample(timestamp = 60_000L, cpuTempC = 76.5),
            state = state
        )

        assertEquals(AdaptiveWorkerAction.SetWorkers(6), decision.action)
    }

    @Test
    fun stableCoolDeviceAddsOneWorker() {
        val state = state(workers = 6, stableSinceMillis = 0L)
        val decision = policy.evaluate(
            sample = sample(
                timestamp = 200_000L,
                cpuTempC = 65.0,
                cpuFrequencyHz = 1_000_000L,
                cpuMaxFrequencyHz = 1_000_000L,
                thermalStatus = ThermalStatus.LIGHT
            ),
            state = state
        )

        assertEquals(AdaptiveWorkerAction.SetWorkers(7), decision.action)
    }

    @Test
    fun coolDeviceWaitsForStabilityWindow() {
        val state = state(workers = 6, stableSinceMillis = 0L)
        val decision = policy.evaluate(
            sample = sample(
                timestamp = 100_000L,
                cpuTempC = 65.0,
                cpuFrequencyHz = 1_000_000L,
                cpuMaxFrequencyHz = 1_000_000L,
                thermalStatus = ThermalStatus.LIGHT
            ),
            state = state
        )

        assertEquals(AdaptiveWorkerAction.None, decision.action)
        assertEquals(0L, decision.state.stableSinceMillis)
    }

    @Test
    fun neverExceedsMaximum() {
        val state = state(workers = 8, stableSinceMillis = 0L)
        val decision = policy.evaluate(
            sample = sample(
                timestamp = 300_000L,
                cpuTempC = 60.0,
                cpuFrequencyHz = 1_000_000L,
                cpuMaxFrequencyHz = 1_000_000L
            ),
            state = state
        )

        assertEquals(AdaptiveWorkerAction.None, decision.action)
        assertEquals(8, decision.state.workers)
    }

    @Test
    fun missingSignalsLeaveWorkersAlone() {
        val state = state(workers = 7, stableSinceMillis = 0L)
        val decision = policy.evaluate(
            sample = sample(timestamp = 300_000L),
            state = state
        )

        assertEquals(AdaptiveWorkerAction.None, decision.action)
        assertTrue(decision.state.stableSinceMillis == null)
    }

    private fun state(
        workers: Int,
        stableSinceMillis: Long? = null,
        previousTempC: Double? = null,
        previousTimestampMillis: Long? = null
    ) = AdaptiveState(
        workers = workers,
        minWorkers = 6,
        maxWorkers = 8,
        stableSinceMillis = stableSinceMillis,
        previousTempC = previousTempC,
        previousTimestampMillis = previousTimestampMillis
    )

    private fun sample(
        timestamp: Long,
        cpuTempC: Double? = null,
        cpuFrequencyHz: Long? = null,
        cpuMaxFrequencyHz: Long? = null,
        thermalStatus: ThermalStatus = ThermalStatus.UNKNOWN
    ) = AdaptiveSample(
        timestampMillis = timestamp,
        cpuTempC = cpuTempC,
        cpuFrequencyHz = cpuFrequencyHz,
        cpuMaxFrequencyHz = cpuMaxFrequencyHz,
        thermalStatus = thermalStatus
    )
}

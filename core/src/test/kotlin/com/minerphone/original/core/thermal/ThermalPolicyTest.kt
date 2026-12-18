package com.minerphone.original.core.thermal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThermalPolicyTest {
    private val policy = ThermalPolicy(maxWorkers = 8)

    @Test
    fun throttlesAtCpuThreshold() {
        val action = policy.evaluate(
            sample = ThermalSample(cpuTempC = 82.0, batteryTempC = 35.0),
            state = ThermalState(currentWorkers = 8),
            nowMillis = 1_000L
        )

        assertTrue(action is ThermalAction.Throttle)
        action as ThermalAction.Throttle
        assertEquals(6, action.workers)
        assertEquals(61_000L, action.cooldownUntilMillis)
    }

    @Test
    fun respectsThrottleCooldown() {
        val action = policy.evaluate(
            sample = ThermalSample(cpuTempC = 83.0, batteryTempC = 35.0),
            state = ThermalState(
                currentWorkers = 6,
                throttleUntilMillis = 61_000L
            ),
            nowMillis = 60_000L
        )

        assertEquals(ThermalAction.None, action)
    }

    @Test
    fun throttlesAgainAfterCooldown() {
        val action = policy.evaluate(
            sample = ThermalSample(cpuTempC = 83.0, batteryTempC = 35.0),
            state = ThermalState(
                currentWorkers = 6,
                throttleUntilMillis = 61_000L
            ),
            nowMillis = 61_000L
        )

        assertTrue(action is ThermalAction.Throttle)
        assertEquals(4, (action as ThermalAction.Throttle).workers)
    }

    @Test
    fun throttleNeverDropsBelowOneWorker() {
        val action = policy.evaluate(
            sample = ThermalSample(cpuTempC = 84.0, batteryTempC = 35.0),
            state = ThermalState(currentWorkers = 2),
            nowMillis = 1_000L
        )

        assertEquals(1, (action as ThermalAction.Throttle).workers)
    }

    @Test
    fun pausesAtCpuPauseThreshold() {
        val action = policy.evaluate(
            sample = ThermalSample(cpuTempC = 85.0, batteryTempC = 35.0),
            state = ThermalState(currentWorkers = 6),
            nowMillis = 1_000L
        )

        assertEquals(ThermalAction.Pause, action)
    }

    @Test
    fun pausesOnSevereBatteryTemperature() {
        val action = policy.evaluate(
            sample = ThermalSample(cpuTempC = 70.0, batteryTempC = 46.0),
            state = ThermalState(currentWorkers = 6),
            nowMillis = 1_000L
        )

        assertEquals(ThermalAction.Pause, action)
    }

    @Test
    fun pausesOnSevereThermalStatus() {
        val action = policy.evaluate(
            sample = ThermalSample(
                cpuTempC = 70.0,
                batteryTempC = 35.0,
                thermalStatus = ThermalStatus.SEVERE
            ),
            state = ThermalState(currentWorkers = 6),
            nowMillis = 1_000L
        )

        assertEquals(ThermalAction.Pause, action)
    }

    @Test
    fun throttlesOnModerateBatteryTemperature() {
        val action = policy.evaluate(
            sample = ThermalSample(cpuTempC = 70.0, batteryTempC = 44.0),
            state = ThermalState(currentWorkers = 8),
            nowMillis = 1_000L
        )

        assertEquals(6, (action as ThermalAction.Throttle).workers)
    }

    @Test
    fun doesNotResumeBeforeCooldown() {
        val action = policy.evaluate(
            sample = ThermalSample(cpuTempC = 70.0, batteryTempC = 35.0),
            state = ThermalState(
                paused = true,
                pauseStartedAtMillis = 1_000L,
                currentWorkers = 0
            ),
            nowMillis = 300_999L
        )

        assertEquals(ThermalAction.None, action)
    }

    @Test
    fun doesNotResumeWhileHot() {
        val action = policy.evaluate(
            sample = ThermalSample(cpuTempC = 76.0, batteryTempC = 35.0),
            state = ThermalState(
                paused = true,
                pauseStartedAtMillis = 1_000L,
                currentWorkers = 0
            ),
            nowMillis = 301_000L
        )

        assertEquals(ThermalAction.None, action)
    }

    @Test
    fun resumesAfterCooldownAndCoolConditions() {
        val action = policy.evaluate(
            sample = ThermalSample(
                cpuTempC = 75.0,
                batteryTempC = 44.0,
                thermalStatus = ThermalStatus.LIGHT
            ),
            state = ThermalState(
                paused = true,
                pauseStartedAtMillis = 1_000L,
                currentWorkers = 0
            ),
            nowMillis = 301_000L
        )

        assertEquals(ThermalAction.Resume(8), action)
    }

    @Test
    fun restoresAfterCooldownWhenCool() {
        val action = policy.evaluate(
            sample = ThermalSample(cpuTempC = 74.0, batteryTempC = 43.0),
            state = ThermalState(
                currentWorkers = 4,
                throttleUntilMillis = 10_000L
            ),
            nowMillis = 10_000L
        )

        assertEquals(ThermalAction.Restore(8), action)
    }

    @Test
    fun doesNotRestoreBeforeCooldown() {
        val action = policy.evaluate(
            sample = ThermalSample(cpuTempC = 70.0, batteryTempC = 35.0),
            state = ThermalState(
                currentWorkers = 4,
                throttleUntilMillis = 10_000L
            ),
            nowMillis = 9_999L
        )

        assertEquals(ThermalAction.None, action)
    }

    @Test
    fun missingSensorsDoNotTriggerAction() {
        val action = policy.evaluate(
            sample = ThermalSample(cpuTempC = null, batteryTempC = null),
            state = ThermalState(currentWorkers = 8),
            nowMillis = 1_000L
        )

        assertEquals(ThermalAction.None, action)
    }
}

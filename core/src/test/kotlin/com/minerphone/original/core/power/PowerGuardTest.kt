package com.minerphone.original.core.power

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerGuardTest {
    private val guard = PowerGuard(maxWorkers = 8)

    @Test
    fun unpluggedDeviceIsNotGuarded() {
        val action = guard.evaluate(
            sample = PowerSample(
                plugged = false,
                batteryPercent = 20,
                currentMa = -2_000.0,
                voltageV = 3.6
            ),
            currentWorkers = 8
        )

        assertEquals(PowerAction.None, action)
    }

    @Test
    fun strongChargerIsNotGuarded() {
        val action = guard.evaluate(
            sample = PowerSample(
                plugged = true,
                batteryPercent = 80,
                currentMa = 900.0,
                voltageV = 4.2
            ),
            currentWorkers = 8
        )

        assertEquals(PowerAction.None, action)
    }

    @Test
    fun weakChargerThrottlesWorkers() {
        val action = guard.evaluate(
            sample = PowerSample(
                plugged = true,
                batteryPercent = 70,
                currentMa = -300.0,
                voltageV = 4.0
            ),
            currentWorkers = 8
        )

        assertTrue(action is PowerAction.Throttle)
        assertEquals(6, (action as PowerAction.Throttle).workers)
    }

    @Test
    fun severeDischargePauses() {
        val action = guard.evaluate(
            sample = PowerSample(
                plugged = true,
                batteryPercent = 60,
                currentMa = -701.0,
                voltageV = 4.0
            ),
            currentWorkers = 8
        )

        assertEquals(PowerAction.Pause, action)
    }

    @Test
    fun lowVoltagePauses() {
        val action = guard.evaluate(
            sample = PowerSample(
                plugged = true,
                batteryPercent = 60,
                currentMa = -100.0,
                voltageV = 3.49
            ),
            currentWorkers = 8
        )

        assertEquals(PowerAction.Pause, action)
    }

    @Test
    fun safeChargerRestoresWorkersAfterThrottle() {
        val action = guard.evaluate(
            sample = PowerSample(
                plugged = true,
                batteryPercent = 70,
                currentMa = 400.0,
                voltageV = 4.1
            ),
            currentWorkers = 2
        )

        assertEquals(PowerAction.Restore(8), action)
    }

    @Test
    fun unpluggingRestoresWorkersAfterThrottle() {
        val action = guard.evaluate(
            sample = PowerSample(
                plugged = false,
                batteryPercent = 60,
                currentMa = -2_000.0,
                voltageV = 3.6
            ),
            currentWorkers = 1
        )

        assertEquals(PowerAction.Restore(8), action)
    }

    @Test
    fun weakChargerDoesNotRestoreAtMinimum() {
        val action = guard.evaluate(
            sample = PowerSample(
                plugged = true,
                batteryPercent = 60,
                currentMa = -350.0,
                voltageV = 4.0
            ),
            currentWorkers = 1
        )

        assertEquals(PowerAction.None, action)
    }

    @Test
    fun safeChargerAtMaximumDoesNotRestore() {
        val action = guard.evaluate(
            sample = PowerSample(
                plugged = true,
                batteryPercent = 80,
                currentMa = 900.0,
                voltageV = 4.2
            ),
            currentWorkers = 8
        )

        assertEquals(PowerAction.None, action)
    }

    @Test
    fun throttleNeverDropsBelowOneWorker() {
        val action = guard.evaluate(
            sample = PowerSample(
                plugged = true,
                batteryPercent = 60,
                currentMa = -350.0,
                voltageV = 4.0
            ),
            currentWorkers = 2
        )

        assertEquals(1, (action as PowerAction.Throttle).workers)
    }

    @Test
    fun resumeRequiresSafeCharger() {
        val unsafe = PowerSample(
            plugged = true,
            batteryPercent = 60,
            currentMa = -350.0,
            voltageV = 4.0
        )
        val safe = PowerSample(
            plugged = true,
            batteryPercent = 60,
            currentMa = 400.0,
            voltageV = 4.1
        )

        assertEquals(false, guard.canResume(unsafe))
        assertEquals(true, guard.canResume(safe))
    }
}

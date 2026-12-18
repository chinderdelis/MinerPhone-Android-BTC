package com.minerphone.original.core.power

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PowerGovernorTest {
    private val weak = PowerSample(true, 60, -900.0, 4.0)
    private val safe = PowerSample(true, 60, 400.0, 4.1)

    private fun governor() = PowerGovernor(PowerGuard(maxWorkers = 8), maxWorkers = 8)

    @Test
    fun resumeWaitsAndRampsUp() {
        val governor = governor()
        assertEquals(PowerCommand.Pause, governor.evaluate(weak, 0))
        assertNull(governor.evaluate(safe, 5_000))
        assertEquals(PowerCommand.Resume(4), governor.evaluate(safe, 60_000))
        assertNull(governor.evaluate(safe, 65_000))
        assertEquals(PowerCommand.SetWorkers(6), governor.evaluate(safe, 120_000))
    }

    @Test
    fun repeatedPausesGetLonger() {
        val governor = governor()
        governor.evaluate(weak, 0)
        governor.evaluate(safe, 60_000)
        assertEquals(PowerCommand.Pause, governor.evaluate(weak, 65_000))
        assertNull(governor.evaluate(safe, 125_000))
        assertEquals(PowerCommand.Resume(4), governor.evaluate(safe, 185_000))
    }

    @Test
    fun lowBatteryWithoutChargerPauses() {
        val governor = governor()
        val low = PowerSample(false, 15, -900.0, 3.7)
        assertEquals(PowerCommand.Pause, governor.evaluate(low, 0))
        assertNull(governor.evaluate(low, 120_000))
    }

    @Test
    fun currentUnitAndSignAreNormalized() {
        val current = BatteryCurrent()
        assertEquals(-500.0, current.milliAmps(-500_000, false)!!, 0.0)
        assertEquals(-500.0, current.milliAmps(-500, true)!!, 0.0)
        repeat(3) { current.milliAmps(600_000, false) }
        assertEquals(true, current.inverted)
        assertEquals(400.0, current.milliAmps(-400_000, true)!!, 0.0)
    }
}

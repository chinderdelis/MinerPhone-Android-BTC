package com.minerphone.original.core.device

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkerCalibrationTest {
    @Test
    fun skipsWorkersThatAddAlmostNothing() {
        val rates = listOf(10.0, 20.0, 30.0, 39.0, 40.0, 38.0)
        assertEquals(4, WorkerCalibration.best(6) { rates[it - 1] })
    }

    @Test
    fun usesEveryCoreWhenScalingIsLinear() {
        assertEquals(8, WorkerCalibration.best(8) { it * 10.0 })
    }
}

package com.minerphone.original.core.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkerPlannerTest {
    @Test
    fun eightCoreDeviceStartsAtSixWorkers() {
        assertEquals(6, WorkerPlanner.recommend(8, 8))
    }

    @Test
    fun sixCoreDeviceStartsAtFourWorkers() {
        assertEquals(4, WorkerPlanner.recommend(6, 8))
    }

    @Test
    fun fourCoreDeviceStartsAtThreeWorkers() {
        assertEquals(3, WorkerPlanner.recommend(4, 8))
    }

    @Test
    fun lowCoreDeviceStartsAtOneWorker() {
        assertEquals(1, WorkerPlanner.recommend(2, 8))
    }

    @Test
    fun recommendationNeverExceedsUserMaximum() {
        assertEquals(3, WorkerPlanner.recommend(8, 3))
    }

    @Test
    fun manualPlanUsesMaximum() {
        val plan = WorkerPlanner.plan(
            availableProcessors = 8,
            maxWorkers = 8,
            automatic = false
        )

        assertEquals(8, plan.workers)
        assertFalse(plan.automatic)
        assertEquals(8, plan.maxWorkers)
    }

    @Test
    fun automaticPlanIsConservative() {
        val plan = WorkerPlanner.plan(
            availableProcessors = 8,
            maxWorkers = 8,
            automatic = true
        )

        assertEquals(6, plan.workers)
        assertTrue(plan.automatic)
    }
}

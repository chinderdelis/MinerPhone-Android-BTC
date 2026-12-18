package com.minerphone.original.core.device

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkerBudgetTest {
    @Test
    fun effectiveWorkersUseTheLowestRequest() {
        val budget = WorkerBudget(maxWorkers = 8)

        assertEquals(6, budget.set(WorkerSource.ADAPTIVE, 6))
        assertEquals(6, budget.set(WorkerSource.THERMAL, 8))
        assertEquals(4, budget.set(WorkerSource.POWER, 4))
    }

    @Test
    fun clearingARequestRestoresTheNextLimit() {
        val budget = WorkerBudget(maxWorkers = 8)
        budget.set(WorkerSource.ADAPTIVE, 6)
        budget.set(WorkerSource.THERMAL, 4)

        assertEquals(6, budget.clear(WorkerSource.THERMAL))
        assertEquals(8, budget.clear(WorkerSource.ADAPTIVE))
    }

    @Test
    fun requestsAreClampedToValidRange() {
        val budget = WorkerBudget(maxWorkers = 8)

        assertEquals(1, budget.set(WorkerSource.THERMAL, 0))
        assertEquals(1, budget.set(WorkerSource.POWER, 20))
    }

    @Test
    fun emptyBudgetUsesMaximum() {
        val budget = WorkerBudget(maxWorkers = 8)

        assertEquals(8, budget.effective())
    }
}

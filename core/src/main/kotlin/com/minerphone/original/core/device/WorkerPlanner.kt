package com.minerphone.original.core.device

data class WorkerPlan(
    val workers: Int,
    val automatic: Boolean,
    val maxWorkers: Int
)

object WorkerPlanner {
    fun recommend(availableProcessors: Int, maxWorkers: Int): Int {
        require(availableProcessors > 0) {
            "availableProcessors must be positive"
        }
        require(maxWorkers > 0) { "maxWorkers must be positive" }

        val conservative = when {
            availableProcessors >= 8 -> 6
            availableProcessors >= 6 -> 4
            availableProcessors >= 4 -> 3
            else -> 1
        }

        return conservative
            .coerceAtMost(maxWorkers)
            .coerceAtLeast(1)
    }

    fun plan(
        availableProcessors: Int,
        maxWorkers: Int,
        automatic: Boolean
    ): WorkerPlan {
        val workers = if (automatic) {
            recommend(availableProcessors, maxWorkers)
        } else {
            maxWorkers
        }

        return WorkerPlan(
            workers = workers,
            automatic = automatic,
            maxWorkers = maxWorkers
        )
    }
}

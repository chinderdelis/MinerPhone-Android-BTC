package com.minerphone.original.core.device

enum class WorkerSource {
    THERMAL,
    POWER,
    ADAPTIVE
}

class WorkerBudget(
    private val maxWorkers: Int
) {
    private val desired = mutableMapOf<WorkerSource, Int>()

    init {
        require(maxWorkers > 0) { "maxWorkers must be positive" }
    }

    @Synchronized
    fun set(source: WorkerSource, workers: Int): Int {
        desired[source] = workers.coerceIn(1, maxWorkers)
        return effectiveLocked()
    }

    @Synchronized
    fun clear(source: WorkerSource): Int {
        desired.remove(source)
        return effectiveLocked()
    }

    @Synchronized
    fun effective(): Int = effectiveLocked()

    private fun effectiveLocked(): Int =
        desired.values.minOrNull() ?: maxWorkers
}

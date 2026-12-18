package com.minerphone.original.service

import com.minerphone.original.config.MiningStats
import com.minerphone.original.core.mining.MiningCoordinator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object MiningStateStore {
    private val mutableStatus = MutableStateFlow(MiningCoordinator.Status())
    private val mutableStats = MutableStateFlow(MiningStats())

    val status: StateFlow<MiningCoordinator.Status> = mutableStatus.asStateFlow()
    val stats: StateFlow<MiningStats> = mutableStats.asStateFlow()

    private val mutableHistory = MutableStateFlow(emptyList<Float>())

    /** One hashrate sample per second, last five minutes. */
    val history: StateFlow<List<Float>> = mutableHistory.asStateFlow()

    private var sampledAt = 0L

    fun update(status: MiningCoordinator.Status) {
        val now = System.nanoTime()
        if (status.sessionStartedAtMillis != null && now - sampledAt >= 1_000_000_000L) {
            sampledAt = now
            mutableHistory.value =
                (mutableHistory.value + status.hashesPerSecond.toFloat()).takeLast(300)
        }
        mutableStatus.value = status
    }

    fun updateStats(stats: MiningStats) {
        mutableStats.value = stats
    }
}

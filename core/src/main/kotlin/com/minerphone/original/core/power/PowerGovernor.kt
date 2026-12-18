package com.minerphone.original.core.power

sealed interface PowerCommand {
    data object Pause : PowerCommand

    data class Resume(val workers: Int) : PowerCommand

    data class SetWorkers(val workers: Int) : PowerCommand
}

/**
 * Adds time to [PowerGuard]: changes are spaced out, workers come back a step at
 * a time, and each pause that follows soon after a resume lasts twice as long.
 */
class PowerGovernor(
    private val guard: PowerGuard,
    private val maxWorkers: Int,
    private val cooldownMillis: Long = 60_000L,
    private val maxPauseMillis: Long = 600_000L,
    private val step: Int = 2
) {
    private var workers = maxWorkers
    private var paused = false
    private var changedAt: Long? = null
    private var resumedAt: Long? = null
    private var pauseMillis = cooldownMillis

    fun evaluate(sample: PowerSample, nowMillis: Long): PowerCommand? {
        val last = changedAt
        val elapsed = if (last == null) Long.MAX_VALUE else nowMillis - last

        if (paused) {
            if (elapsed < pauseMillis || !guard.canResume(sample)) {
                return null
            }
            paused = false
            workers = (maxWorkers / 2).coerceAtLeast(1)
            changedAt = nowMillis
            resumedAt = nowMillis
            return PowerCommand.Resume(workers)
        }

        return when (val action = guard.evaluate(sample, workers)) {
            PowerAction.None -> null

            PowerAction.Pause -> {
                val since = resumedAt
                pauseMillis = if (since != null && nowMillis - since < maxPauseMillis) {
                    (pauseMillis * 2).coerceAtMost(maxPauseMillis)
                } else {
                    cooldownMillis
                }
                paused = true
                changedAt = nowMillis
                PowerCommand.Pause
            }

            is PowerAction.Throttle -> change(action.workers, elapsed, nowMillis)

            is PowerAction.Restore -> change(
                minOf(action.workers, workers + step),
                elapsed,
                nowMillis
            )
        }
    }

    private fun change(next: Int, elapsed: Long, nowMillis: Long): PowerCommand? {
        if (elapsed < cooldownMillis || next == workers) {
            return null
        }
        workers = next
        changedAt = nowMillis
        return PowerCommand.SetWorkers(next)
    }
}

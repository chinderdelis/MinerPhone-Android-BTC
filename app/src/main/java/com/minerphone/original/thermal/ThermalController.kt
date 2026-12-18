package com.minerphone.original.thermal

import android.os.SystemClock
import com.minerphone.original.core.thermal.ThermalAction
import com.minerphone.original.core.thermal.ThermalPolicy
import com.minerphone.original.core.thermal.ThermalState
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class ThermalController(
    private val monitor: ThermalMonitor,
    private val policy: ThermalPolicy,
    private val listener: Listener,
    private val intervalMillis: Long = 5_000L
) {
    interface Listener {
        fun onThrottle(workers: Int)
        fun onPause()
        fun onResume(workers: Int)
        fun onRestore(workers: Int)
    }

    private val running = AtomicBoolean(false)

    @Volatile
    private var state = ThermalState(currentWorkers = 1)

    private var thread: Thread? = null

    init {
        require(intervalMillis > 0) { "intervalMillis must be positive" }
    }

    val stateSnapshot: ThermalState
        get() = state

    fun pauseRemainingMillis(
        nowMillis: Long = SystemClock.elapsedRealtime()
    ): Long? {
        if (!state.paused) {
            return null
        }
        val deadline = state.pauseStartedAtMillis + policy.pauseCooldownMillis
        return (deadline - nowMillis).coerceAtLeast(0L)
    }

    fun start(initialWorkers: Int) {
        stop()
        state = ThermalState(currentWorkers = initialWorkers)
        running.set(true)
        thread = thread(
            start = true,
            isDaemon = true,
            name = "thermal-monitor"
        ) {
            loop()
        }
    }

    fun stop() {
        running.set(false)
        thread?.interrupt()
        thread = null
    }

    private fun loop() {
        while (running.get()) {
            val now = SystemClock.elapsedRealtime()
            val sample = monitor.sample()
            val action = policy.evaluate(sample, state, now)
            apply(action, now)

            try {
                Thread.sleep(intervalMillis)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private fun apply(action: ThermalAction, nowMillis: Long) {
        when (action) {
            ThermalAction.None -> Unit

            is ThermalAction.Throttle -> {
                state = state.copy(
                    currentWorkers = action.workers,
                    throttleUntilMillis = action.cooldownUntilMillis
                )
                listener.onThrottle(action.workers)
            }

            ThermalAction.Pause -> {
                state = state.copy(
                    paused = true,
                    pauseStartedAtMillis = nowMillis
                )
                listener.onPause()
            }

            is ThermalAction.Resume -> {
                state = state.copy(
                    paused = false,
                    pauseStartedAtMillis = 0L,
                    throttleUntilMillis = 0L,
                    currentWorkers = action.workers
                )
                listener.onResume(action.workers)
            }

            is ThermalAction.Restore -> {
                state = state.copy(
                    currentWorkers = action.workers,
                    throttleUntilMillis = 0L
                )
                listener.onRestore(action.workers)
            }
        }
    }
}

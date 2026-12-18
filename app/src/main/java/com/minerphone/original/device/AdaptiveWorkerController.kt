package com.minerphone.original.device

import android.os.SystemClock
import com.minerphone.original.core.device.AdaptiveSample
import com.minerphone.original.core.device.AdaptiveState
import com.minerphone.original.core.device.AdaptiveWorkerAction
import com.minerphone.original.core.device.AdaptiveWorkerPolicy
import com.minerphone.original.thermal.ThermalMonitor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class AdaptiveWorkerController(
    private val thermalMonitor: ThermalMonitor,
    private val frequencyMonitor: CpuFrequencyMonitor,
    private val policy: AdaptiveWorkerPolicy,
    private val listener: Listener,
    private val intervalMillis: Long = 15_000L
) {
    interface Listener {
        fun onWorkers(workers: Int)
    }

    private val running = AtomicBoolean(false)

    @Volatile
    private var state = AdaptiveState(
        workers = policy.initialWorkers(),
        minWorkers = policy.minimumWorkers,
        maxWorkers = policy.maximumWorkers
    )

    private var thread: Thread? = null

    init {
        require(intervalMillis > 0) { "intervalMillis must be positive" }
    }

    fun start(initialWorkers: Int) {
        stop()
        state = AdaptiveState(
            workers = initialWorkers.coerceIn(
                policy.minimumWorkers,
                policy.maximumWorkers
            ),
            minWorkers = policy.minimumWorkers,
            maxWorkers = policy.maximumWorkers
        )
        running.set(true)
        thread = thread(
            start = true,
            isDaemon = true,
            name = "adaptive-workers"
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
        // The first sample waits for the load: idle clocks look like throttling.
        try {
            Thread.sleep(intervalMillis)
        } catch (_: InterruptedException) {
            return
        }
        while (running.get()) {
            val thermal = thermalMonitor.sample()
            val frequency = frequencyMonitor.sample()
            val sample = AdaptiveSample(
                timestampMillis = SystemClock.elapsedRealtime(),
                cpuTempC = thermal.cpuTempC,
                cpuFrequencyHz = frequency?.currentHz,
                cpuMaxFrequencyHz = frequency?.maxHz,
                thermalStatus = thermal.thermalStatus
            )

            val decision = policy.evaluate(sample, state)
            state = decision.state
            (decision.action as? AdaptiveWorkerAction.SetWorkers)?.let {
                listener.onWorkers(it.workers)
            }

            try {
                Thread.sleep(intervalMillis)
            } catch (_: InterruptedException) {
                return
            }
        }
    }
}

package com.minerphone.original.power

import android.os.SystemClock
import com.minerphone.original.core.power.PowerCommand
import com.minerphone.original.core.power.PowerGovernor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class PowerGuardController(
    private val monitor: PowerMonitor,
    private val governor: PowerGovernor,
    private val listener: (PowerCommand) -> Unit,
    private val intervalMillis: Long = 5_000L
) {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null

    fun start() {
        running.set(true)
        thread = thread(isDaemon = true, name = "power-guard") {
            try {
                while (running.get()) {
                    governor.evaluate(monitor.sample(), SystemClock.elapsedRealtime())
                        ?.let(listener)
                    Thread.sleep(intervalMillis)
                }
            } catch (_: InterruptedException) {
            }
        }
    }

    fun stop() {
        running.set(false)
        thread?.interrupt()
        thread = null
    }
}

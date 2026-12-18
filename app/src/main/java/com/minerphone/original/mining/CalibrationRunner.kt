package com.minerphone.original.mining

import com.minerphone.original.core.device.WorkerCalibration
import com.minerphone.original.core.mining.OfflineBenchmark
import java.util.concurrent.Executors

data class Calibration(val workers: Int, val hashesPerSecond: Double)

/** Runs the offline benchmark on 1..cores threads. Blocks for several seconds. */
object CalibrationRunner {
    fun run(cores: Int): Calibration {
        val miner = MinerFactory.create()
        val single = OfflineBenchmark(miner).run(500_000).hashesPerSecond
        val perThread = (single * SECONDS_PER_STEP).toInt().coerceIn(100_000, 20_000_000)
        val rates = mutableMapOf<Int, Double>()
        val workers = WorkerCalibration.best(cores) { count ->
            val pool = Executors.newFixedThreadPool(count)
            try {
                val start = System.nanoTime()
                val hashes = pool.invokeAll(
                    List(count) {
                        java.util.concurrent.Callable {
                            OfflineBenchmark(miner).run(perThread).totalHashes
                        }
                    }
                ).sumOf { it.get() }
                (hashes * 1e9 / (System.nanoTime() - start)).also { rates[count] = it }
            } finally {
                pool.shutdown()
            }
        }
        return Calibration(workers, rates.getValue(workers))
    }

    private const val SECONDS_PER_STEP = 1.0
}

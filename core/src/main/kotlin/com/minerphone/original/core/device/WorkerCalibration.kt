package com.minerphone.original.core.device

/** Picks the smallest worker count that gets close to the best throughput. */
object WorkerCalibration {
    fun best(cores: Int, tolerance: Double = 0.95, rate: (Int) -> Double): Int {
        require(cores > 0) { "cores must be positive" }
        val rates = (1..cores).map(rate)
        val target = rates.max() * tolerance
        return rates.indexOfFirst { it >= target } + 1
    }
}

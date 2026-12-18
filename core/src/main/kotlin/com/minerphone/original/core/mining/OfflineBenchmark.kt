package com.minerphone.original.core.mining

data class BenchmarkResult(
    val totalHashes: Long,
    val elapsedNanos: Long
) {
    val hashesPerSecond: Double
        get() = if (elapsedNanos > 0L) {
            totalHashes * 1_000_000_000.0 / elapsedNanos
        } else {
            0.0
        }
}

class OfflineBenchmark(
    private val miner: Miner,
    private val batchIterations: Int = 262_144
) {
    init {
        require(batchIterations > 0) { "batchIterations must be positive" }
    }

    fun run(iterations: Int = 1_000_000): BenchmarkResult {
        require(iterations > 0) { "iterations must be positive" }

        val header = BitcoinHeader.build(
            version = 1,
            previousHash = ByteArray(32),
            merkleRoot = ByteArray(32),
            time = 0x5f5e1000L,
            bits = 0x1d00ffffL,
            nonce = 0L
        )
        val target = ByteArray(32)
        val start = System.nanoTime()
        var hashes = 0L
        var startNonce = 0

        while (hashes < iterations) {
            val remaining = (iterations - hashes).coerceAtMost(
                Int.MAX_VALUE.toLong()
            )
            val batch = remaining.coerceAtMost(batchIterations.toLong()).toInt()
            val result = miner.mine(
                header = header,
                startNonce = startNonce,
                step = 1,
                iterations = batch,
                target = target
            )

            if (result.hashes <= 0L) {
                break
            }

            hashes += result.hashes
            startNonce += result.hashes.toInt()
            if (result.nonce != null) {
                break
            }
        }

        return BenchmarkResult(
            totalHashes = hashes,
            elapsedNanos = System.nanoTime() - start
        )
    }
}

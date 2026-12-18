package com.minerphone.original.core.mining

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineBenchmarkTest {
    @Test
    fun reportsRequestedHashCount() {
        val result = OfflineBenchmark(
            miner = CountingMiner(),
            batchIterations = 100
        ).run(iterations = 1_000)

        assertEquals(1_000L, result.totalHashes)
        assertTrue(result.elapsedNanos > 0L)
        assertTrue(result.hashesPerSecond > 0.0)
    }

    private class CountingMiner : Miner {
        override fun mine(
            header: ByteArray,
            startNonce: Int,
            step: Int,
            iterations: Int,
            target: ByteArray
        ): MineBatchResult = MineBatchResult(
            nonce = null,
            hashes = iterations.toLong()
        )

        override fun hashHeader(header: ByteArray, nonce: Int): ByteArray =
            ByteArray(32)

        override fun backendName(): String = "counting"
    }
}

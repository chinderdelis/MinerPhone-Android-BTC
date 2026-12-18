package com.minerphone.original.core.mining

import com.minerphone.original.core.crypto.Sha256
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackendSelfTestTest {
    @Test
    fun passesWithConsistentMiner() {
        val result = BackendSelfTest(WorkingMiner()).run()
        assertTrue(result.passed)
        assertTrue(result.detail.contains("SHA-256d"))
    }

    @Test
    fun failsOnHeaderHashMismatch() {
        val result = BackendSelfTest(WrongHashMiner()).run()
        assertFalse(result.passed)
        assertTrue(result.detail.contains("hash mismatch"))
    }

    @Test
    fun failsOnMineResultMismatch() {
        val result = BackendSelfTest(WrongMineMiner()).run()
        assertFalse(result.passed)
        assertTrue(result.detail.contains("mine result"))
    }

    private open class WorkingMiner : Miner {
        override fun mine(
            header: ByteArray,
            startNonce: Int,
            step: Int,
            iterations: Int,
            target: ByteArray
        ): MineBatchResult = MineBatchResult(
            nonce = startNonce.toLong(),
            hashes = iterations.toLong()
        )

        override fun hashHeader(header: ByteArray, nonce: Int): ByteArray {
            val copy = header.copyOf()
            BitcoinHeader.setNonce(copy, nonce.toLong())
            return Sha256.hashd(copy)
        }

        override fun backendName(): String = "working"
    }

    private class WrongHashMiner : WorkingMiner() {
        override fun hashHeader(header: ByteArray, nonce: Int): ByteArray =
            ByteArray(32)
    }

    private class WrongMineMiner : WorkingMiner() {
        override fun mine(
            header: ByteArray,
            startNonce: Int,
            step: Int,
            iterations: Int,
            target: ByteArray
        ): MineBatchResult = MineBatchResult(nonce = null, hashes = 0L)
    }
}

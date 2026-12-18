package com.minerphone.original.core.mining

import com.minerphone.original.core.crypto.Sha256
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KotlinMinerTest {
    private val miner = KotlinMiner()

    @Test
    fun hashHeaderMatchesDoubleSha256() {
        val header = sampleHeader()
        for (nonce in intArrayOf(0, 1, 0x12345678, -1)) {
            val stamped = header.copyOf()
            BitcoinHeader.setNonce(stamped, nonce.toLong())
            assertArrayEquals(
                Sha256.hashd(stamped),
                miner.hashHeader(header, nonce)
            )
        }
    }

    @Test
    fun mineFindsNonceAtExactTarget() {
        val header = sampleHeader()
        val nonce = 0x12345678
        val digest = miner.hashHeader(header, nonce)
        val target = Target.toBytes(
            java.math.BigInteger(1, digest.reversedArray())
        )

        val result = miner.mine(
            header = header,
            startNonce = nonce,
            step = 1,
            iterations = 1,
            target = target
        )

        assertEquals(nonce.toLong(), result.nonce)
        assertEquals(1L, result.hashes)
    }

    @Test
    fun mineReturnsNullWithoutMatch() {
        val result = miner.mine(
            header = sampleHeader(),
            startNonce = 100,
            step = 3,
            iterations = 7,
            target = ByteArray(32)
        )

        assertNull(result.nonce)
        assertEquals(7L, result.hashes)
    }

    @Test
    fun mineReturnsFirstCandidateWithFullTarget() {
        val result = miner.mine(
            header = sampleHeader(),
            startNonce = 7,
            step = 5,
            iterations = 4,
            target = ByteArray(32) { 0xff.toByte() }
        )

        assertEquals(7L, result.nonce)
        assertEquals(1L, result.hashes)
    }

    @Test
    fun selfTestPasses() {
        val result = BackendSelfTest(KotlinMiner()).run()
        assertEquals(true, result.passed)
    }

    private fun sampleHeader(): ByteArray = BitcoinHeader.build(
        version = 0x20000000,
        previousHash = ByteArray(32) { it.toByte() },
        merkleRoot = ByteArray(32) { (31 - it).toByte() },
        time = 0x5f5e1000L,
        bits = 0x1d00ffffL,
        nonce = 0L
    )
}

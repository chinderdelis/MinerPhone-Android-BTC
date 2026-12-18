package com.minerphone.original.core.mining

import com.minerphone.original.core.stratum.StratumJob
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiningJobTest {
    private val job = StratumJob(
        jobId = "job-1",
        previousHash = (0 until 32).joinToString("") { "%02x".format(it) },
        coinbase1 = "0102",
        coinbase2 = "0304",
        merkleBranches = listOf("aa".repeat(32)),
        version = "20000000",
        networkBits = "1d00ffff",
        networkTime = "5f5e1000",
        cleanJobs = true
    )

    @Test
    fun buildsCoinbaseMerkleRootAndHeader() {
        val miningJob = MiningJob.from(
            job = job,
            extranonce1 = "aabb",
            extranonce2 = "00000001",
            target = Target.fromDifficulty(1.0)
        )

        val coinbase = Hex.decode("0102aabb000000010304")
        val expectedMerkle = MerkleRoot.compute(
            coinbase,
            listOf(Hex.decode("aa".repeat(32)))
        )

        assertArrayEquals(expectedMerkle, miningJob.merkleRoot)
        assertEquals(80, miningJob.header.size)
        assertArrayEquals(
            byteArrayOf(0x00, 0x00, 0x00, 0x20),
            miningJob.header.copyOfRange(0, 4)
        )
        assertArrayEquals(
            stratumPreviousHash(job.previousHash),
            miningJob.header.copyOfRange(4, 36)
        )
        assertArrayEquals(
            expectedMerkle,
            miningJob.header.copyOfRange(36, 68)
        )
        assertArrayEquals(
            byteArrayOf(0x00, 0x10, 0x5e, 0x5f),
            miningJob.header.copyOfRange(68, 72)
        )
        assertArrayEquals(
            byteArrayOf(0xff.toByte(), 0xff.toByte(), 0x00, 0x1d),
            miningJob.header.copyOfRange(72, 76)
        )
        assertArrayEquals(
            ByteArray(4),
            miningJob.header.copyOfRange(76, 80)
        )
    }

    @Test
    fun reversesStratumPreviousHashWords() {
        val miningJob = MiningJob.from(
            job = job,
            extranonce1 = "aabb",
            extranonce2 = "00000001",
            target = Target.fromDifficulty(1.0)
        )

        assertArrayEquals(
            stratumPreviousHash(job.previousHash),
            miningJob.header.copyOfRange(4, 36)
        )
    }

    private fun stratumPreviousHash(value: String): ByteArray {
        val bytes = Hex.decode(value)
        return ByteArray(bytes.size) { index ->
            val offset = index and 0x1c
            bytes[offset + 3 - (index and 0x03)]
        }
    }

    @Test
    fun headerWithNonceUsesLittleEndianStorage() {
        val miningJob = MiningJob.from(
            job = job,
            extranonce1 = "aabb",
            extranonce2 = "00000001",
            target = Target.fromDifficulty(1.0)
        )

        val header = miningJob.headerWithNonce(0x7c2bac1dL)
        assertArrayEquals(
            byteArrayOf(0x1d, 0xac.toByte(), 0x2b, 0x7c),
            header.copyOfRange(76, 80)
        )
    }

    @Test
    fun formatsSubmitNonceAsBigEndianHex() {
        assertEquals("7c2bac1d", MiningJob.nonceHex(0x7c2bac1dL))
        assertEquals("00000001", MiningJob.nonceHex(1L))
    }

    @Test
    fun checksTarget() {
        val miningJob = MiningJob.from(
            job = job,
            extranonce1 = "aabb",
            extranonce2 = "00000001",
            target = Target.fromDifficulty(1.0)
        )

        assertTrue(miningJob.accepts(ByteArray(32)))
        assertFalse(miningJob.accepts(ByteArray(32) { 0xff.toByte() }))
    }

    @Test
    fun detectsNetworkBlockCandidate() {
        val miningJob = MiningJob.from(
            job = job,
            extranonce1 = "aabb",
            extranonce2 = "00000001",
            target = Target.fromDifficulty(1.0)
        )

        assertTrue(miningJob.isBlockCandidate(ByteArray(32)))
        assertFalse(miningJob.isBlockCandidate(ByteArray(32) { 0xff.toByte() }))
    }
}

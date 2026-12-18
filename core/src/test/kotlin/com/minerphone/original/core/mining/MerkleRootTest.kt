package com.minerphone.original.core.mining

import com.minerphone.original.core.crypto.Sha256
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class MerkleRootTest {
    @Test
    fun singleCoinbaseIsDoubleHashed() {
        val coinbase = "minerphone".toByteArray()
        assertArrayEquals(
            Sha256.hashd(coinbase),
            MerkleRoot.compute(coinbase, emptyList())
        )
    }

    @Test
    fun branchesAreAppliedInOrder() {
        val coinbase = "minerphone".toByteArray()
        val first = ByteArray(32) { 0x11 }
        val second = ByteArray(32) { 0x22 }

        val expected = Sha256.hashd(
            Sha256.hashd(Sha256.hashd(coinbase) + first) + second
        )

        assertArrayEquals(
            expected,
            MerkleRoot.compute(coinbase, listOf(first, second))
        )
    }
}

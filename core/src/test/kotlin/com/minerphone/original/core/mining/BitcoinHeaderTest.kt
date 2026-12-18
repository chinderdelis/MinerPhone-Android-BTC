package com.minerphone.original.core.mining

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class BitcoinHeaderTest {
    @Test
    fun serializesFieldsInLittleEndian() {
        val previousHash = ByteArray(32) { it.toByte() }
        val merkleRoot = ByteArray(32) { (it + 32).toByte() }
        val header = BitcoinHeader.build(
            version = 1,
            previousHash = previousHash,
            merkleRoot = merkleRoot,
            time = 0x495fab29L,
            bits = 0x1d00ffffL,
            nonce = 0x7c2bac1dL
        )

        assertEquals(80, header.size)
        assertArrayEquals(
            byteArrayOf(0x01, 0x00, 0x00, 0x00),
            header.copyOfRange(0, 4)
        )
        assertArrayEquals(previousHash, header.copyOfRange(4, 36))
        assertArrayEquals(merkleRoot, header.copyOfRange(36, 68))
        assertArrayEquals(
            byteArrayOf(0x29, 0xab.toByte(), 0x5f, 0x49),
            header.copyOfRange(68, 72)
        )
        assertArrayEquals(
            byteArrayOf(0xff.toByte(), 0xff.toByte(), 0x00, 0x1d),
            header.copyOfRange(72, 76)
        )
        assertArrayEquals(
            byteArrayOf(0x1d, 0xac.toByte(), 0x2b, 0x7c),
            header.copyOfRange(76, 80)
        )
    }

    @Test
    fun readsAndWritesUnsignedNonce() {
        val header = ByteArray(80)
        BitcoinHeader.setNonce(header, 0xfedcba98L)
        assertEquals(0xfedcba98L, BitcoinHeader.getNonce(header))
    }
}

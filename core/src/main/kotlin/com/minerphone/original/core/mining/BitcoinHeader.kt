package com.minerphone.original.core.mining

import java.nio.ByteBuffer
import java.nio.ByteOrder

object BitcoinHeader {
    const val SIZE = 80
    const val NONCE_OFFSET = 76

    fun build(
        version: Int,
        previousHash: ByteArray,
        merkleRoot: ByteArray,
        time: Long,
        bits: Long,
        nonce: Long
    ): ByteArray {
        require(previousHash.size == 32) { "previousHash must be 32 bytes" }
        require(merkleRoot.size == 32) { "merkleRoot must be 32 bytes" }

        return ByteBuffer.allocate(SIZE)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(version)
            .put(previousHash)
            .put(merkleRoot)
            .putInt(time.toInt())
            .putInt(bits.toInt())
            .putInt(nonce.toInt())
            .array()
    }

    fun setNonce(header: ByteArray, nonce: Long) {
        require(header.size == SIZE) { "header must be 80 bytes" }
        ByteBuffer.wrap(header)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(NONCE_OFFSET, nonce.toInt())
    }

    fun getNonce(header: ByteArray): Long {
        require(header.size == SIZE) { "header must be 80 bytes" }
        return Integer.toUnsignedLong(
            ByteBuffer.wrap(header)
                .order(ByteOrder.LITTLE_ENDIAN)
                .getInt(NONCE_OFFSET)
        )
    }
}

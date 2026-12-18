package com.minerphone.original.core.mining

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext

object Target {
    val difficultyOne: BigInteger = BigInteger(
        "00000000FFFF0000000000000000000000000000000000000000000000000000",
        16
    )

    fun fromCompact(bits: Long): BigInteger {
        val compact = bits and 0xffffffffL
        require((compact and 0x00800000L) == 0L) { "negative compact target" }

        val exponent = ((compact shr 24) and 0xffL).toInt()
        val mantissa = BigInteger.valueOf(compact and 0x007fffffL)

        return when {
            exponent <= 3 -> mantissa.shiftRight(8 * (3 - exponent))
            else -> mantissa.shiftLeft(8 * (exponent - 3))
        }
    }

    fun fromDifficulty(difficulty: Double): BigInteger {
        require(difficulty > 0.0 && difficulty.isFinite()) {
            "difficulty must be positive and finite"
        }

        return difficultyOne.toBigDecimal()
            .divide(BigDecimal.valueOf(difficulty), MathContext(80))
            .toBigInteger()
    }

    fun isMetBy(hash: ByteArray, target: BigInteger): Boolean {
        require(hash.size == 32) { "hash must be 32 bytes" }
        return BigInteger(1, hash.reversedArray()) <= target
    }

    fun difficultyForHash(hash: ByteArray): Double {
        require(hash.size == 32) { "hash must be 32 bytes" }
        val value = BigInteger(1, hash.reversedArray())
        if (value.signum() == 0) {
            return Double.POSITIVE_INFINITY
        }
        return difficultyOne.toBigDecimal()
            .divide(value.toBigDecimal(), MathContext(80))
            .toDouble()
    }

    fun toBytes(target: BigInteger): ByteArray {
        require(target.signum() >= 0) { "target must be non-negative" }
        require(target.bitLength() <= 256) { "target must fit in 256 bits" }

        val raw = target.toByteArray()
        val copy = if (raw.size > 32) raw.copyOfRange(raw.size - 32, raw.size) else raw
        return ByteArray(32).also { output ->
            copy.copyInto(output, destinationOffset = 32 - copy.size)
        }
    }
}

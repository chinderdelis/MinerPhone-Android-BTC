package com.minerphone.original.core.mining

import java.math.BigInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetTest {
    @Test
    fun decodesGenesisCompactTarget() {
        assertEquals(
            BigInteger(
                "00000000FFFF0000000000000000000000000000000000000000000000000000",
                16
            ),
            Target.fromCompact(0x1d00ffffL)
        )
    }

    @Test
    fun difficultyOneMatchesBitcoinDifficultyOne() {
        assertEquals(Target.difficultyOne, Target.fromDifficulty(1.0))
    }

    @Test
    fun lowerDifficultyProducesLargerTarget() {
        assertEquals(
            Target.difficultyOne.multiply(BigInteger.valueOf(1000)),
            Target.fromDifficulty(0.001)
        )
    }

    @Test
    fun genesisHashMeetsTarget() {
        val genesisDisplayHash = hexToBytes(
            "000000000019d6689c085ae165831e934ff763ae46a2a6c172b3f1b60a8ce26f"
        )
        assertTrue(
            Target.isMetBy(
                genesisDisplayHash.reversedArray(),
                Target.fromCompact(0x1d00ffffL)
            )
        )
    }

    @Test
    fun encodesTargetAsBigEndian32Bytes() {
        val encoded = Target.toBytes(BigInteger.ONE)
        assertTrue(encoded.take(31).all { it == 0.toByte() })
        assertEquals(1.toByte(), encoded.last())

        val zero = Target.toBytes(BigInteger.ZERO)
        assertTrue(zero.all { it == 0.toByte() })
    }

    @Test
    fun computesDifficultyFromHash() {
        val difficultyOneHash = Target.toBytes(Target.difficultyOne).reversedArray()
        assertEquals(1.0, Target.difficultyForHash(difficultyOneHash), 0.000_001)

        val halfDifficultyHash = Target.toBytes(
            Target.difficultyOne.multiply(BigInteger.valueOf(2))
        ).reversedArray()
        assertEquals(
            0.5,
            Target.difficultyForHash(halfDifficultyHash),
            0.000_001
        )
        assertTrue(
            Target.difficultyForHash(ByteArray(32)).isInfinite()
        )
    }

    @Test
    fun maximumHashDoesNotMeetTarget() {
        assertFalse(
            Target.isMetBy(
                ByteArray(32) { 0xff.toByte() },
                Target.fromCompact(0x1d00ffffL)
            )
        )
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { index ->
            hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
}

package com.minerphone.original.core.mining

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoinbasePayoutTest {

    private val userScript = byteArrayOf(0x76, 0xa9.toByte(), 0x14, 1, 2, 3)
    private val otherScript = byteArrayOf(0x76, 0xa9.toByte(), 0x14, 9, 9, 9)

    @Test
    fun fullPayoutMeetsMinimum() {
        val payout = CoinbasePayouts.evaluate(
            coinbase(outputs = listOf(3_125_000_000L to userScript)),
            userScript
        )

        assertTrue(payout.parsed)
        assertEquals(3_125_000_000L, payout.totalSatoshis)
        assertEquals(3_125_000_000L, payout.userSatoshis)
        assertEquals(1.0, payout.userShare, 0.0)
        assertTrue(payout.meetsMinimum(0.98))
    }

    @Test
    fun splitPayoutShareIsMeasured() {
        val payout = CoinbasePayouts.evaluate(
            coinbase(
                outputs = listOf(
                    50L to userScript,
                    50L to otherScript
                )
            ),
            userScript
        )

        assertTrue(payout.parsed)
        assertEquals(100L, payout.totalSatoshis)
        assertEquals(50L, payout.userSatoshis)
        assertEquals(0.5, payout.userShare, 0.0)
        assertFalse(payout.meetsMinimum(0.98))
        assertTrue(payout.meetsMinimum(0.5))
    }

    @Test
    fun payoutToSomeoneElseIsZero() {
        val payout = CoinbasePayouts.evaluate(
            coinbase(outputs = listOf(100L to otherScript)),
            userScript
        )

        assertTrue(payout.parsed)
        assertEquals(100L, payout.totalSatoshis)
        assertEquals(0L, payout.userSatoshis)
        assertFalse(payout.meetsMinimum(0.0 + 0.01))
    }

    @Test
    fun truncatedTransactionIsUnparsed() {
        val complete = coinbase(outputs = listOf(100L to userScript))
        val payout = CoinbasePayouts.evaluate(
            complete.copyOfRange(0, complete.size - 10),
            userScript
        )

        assertFalse(payout.parsed)
    }

    @Test
    fun multipleInputsAreUnparsed() {
        val payout = CoinbasePayouts.evaluate(
            coinbase(inputs = 2, outputs = listOf(100L to userScript)),
            userScript
        )

        assertFalse(payout.parsed)
    }

    @Test
    fun segwitTransactionParses() {
        val payout = CoinbasePayouts.evaluate(
            coinbase(
                outputs = listOf(100L to userScript),
                segwit = true
            ),
            userScript
        )

        assertTrue(payout.parsed)
        assertEquals(100L, payout.userSatoshis)
    }

    private fun coinbase(
        inputs: Int = 1,
        outputs: List<Pair<Long, ByteArray>>,
        segwit: Boolean = false
    ): ByteArray {
        val bytes = mutableListOf<Byte>()
        bytes.addAll(longLittleEndian(2, 4))
        if (segwit) {
            bytes.add(0)
            bytes.add(1)
        }
        bytes.add(inputs.toByte())
        repeat(inputs) {
            bytes.addAll(ByteArray(32).toList())
            bytes.addAll(byteArrayOf(
                0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte()
            ).toList())
            val script = byteArrayOf(0x03, 0x01, 0x02, 0x03)
            bytes.add(script.size.toByte())
            bytes.addAll(script.toList())
            bytes.addAll(byteArrayOf(
                0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte()
            ).toList())
        }
        bytes.add(outputs.size.toByte())
        for ((value, script) in outputs) {
            bytes.addAll(longLittleEndian(value, 8))
            bytes.add(script.size.toByte())
            bytes.addAll(script.toList())
        }
        bytes.addAll(ByteArray(4).toList())
        return bytes.toByteArray()
    }

    private fun longLittleEndian(value: Long, size: Int): List<Byte> =
        List(size) { index -> (value ushr (8 * index)).toByte() }
}

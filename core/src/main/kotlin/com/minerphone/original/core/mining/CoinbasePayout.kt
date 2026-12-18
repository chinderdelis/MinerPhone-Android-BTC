package com.minerphone.original.core.mining

/**
 * Where a coinbase transaction sends the block reward. When [parsed] is
 * false the transaction could not be read and the amounts are meaningless;
 * callers must fail closed in that case.
 */
data class CoinbasePayout(
    val parsed: Boolean,
    val totalSatoshis: Long,
    val userSatoshis: Long
) {
    val userShare: Double
        get() = if (parsed && totalSatoshis > 0L) {
            userSatoshis.toDouble() / totalSatoshis.toDouble()
        } else {
            0.0
        }

    fun meetsMinimum(minimumShare: Double): Boolean =
        parsed && totalSatoshis > 0L && userShare >= minimumShare
}

/**
 * Reads the outputs of a coinbase transaction and totals how much of the
 * reward goes to the script built from the user's own address. This is the
 * miner-side check that a valid block would actually pay the user.
 */
object CoinbasePayouts {

    fun evaluate(transaction: ByteArray, userScript: ByteArray): CoinbasePayout {
        val reader = Reader(transaction)
        if (reader.skip(4) == null) {
            return UNPARSED
        }

        val segwit = reader.peek(0) == 0.toByte() && reader.peekOrNull(1) == 1.toByte()
        if (segwit && reader.skip(2) == null) {
            return UNPARSED
        }

        // A coinbase has exactly one input; skip its prevout, script and
        // sequence fields to reach the outputs.
        val inputCount = reader.varint() ?: return UNPARSED
        if (inputCount != 1L) {
            return UNPARSED
        }
        if (reader.skip(36) == null) {
            return UNPARSED
        }
        val scriptLength = reader.varint() ?: return UNPARSED
        if (scriptLength < 0L || scriptLength > Int.MAX_VALUE.toLong()) {
            return UNPARSED
        }
        if (reader.skip(scriptLength.toInt()) == null) {
            return UNPARSED
        }
        if (reader.skip(4) == null) {
            return UNPARSED
        }

        val outputCount = reader.varint() ?: return UNPARSED
        if (outputCount < 1L || outputCount > 10_000L) {
            return UNPARSED
        }

        var total = 0L
        var toUser = 0L
        var index = 0L
        while (index < outputCount) {
            val value = reader.unsignedLongLittleEndian() ?: return UNPARSED
            if (value < 0L) {
                return UNPARSED
            }
            val length = reader.varint() ?: return UNPARSED
            if (length < 0L || length > Int.MAX_VALUE.toLong()) {
                return UNPARSED
            }
            val script = reader.bytes(length.toInt()) ?: return UNPARSED

            total = try {
                Math.addExact(total, value)
            } catch (overflow: ArithmeticException) {
                return UNPARSED
            }
            if (script.contentEquals(userScript)) {
                toUser = try {
                    Math.addExact(toUser, value)
                } catch (overflow: ArithmeticException) {
                    return UNPARSED
                }
            }
            index += 1L
        }

        // The 4-byte lock time must still be present.
        if (reader.skip(4) == null) {
            return UNPARSED
        }

        return CoinbasePayout(parsed = true, totalSatoshis = total, userSatoshis = toUser)
    }

    private val UNPARSED = CoinbasePayout(
        parsed = false,
        totalSatoshis = 0L,
        userSatoshis = 0L
    )

    private class Reader(
        private val data: ByteArray
    ) {
        private var position = 0

        fun peek(offset: Int): Byte = data.getOrNull(position + offset) ?: 0

        fun peekOrNull(offset: Int): Byte? =
            data.getOrNull(position + offset)

        fun skip(count: Int): Unit? {
            if (count < 0 || position + count > data.size) {
                return null
            }
            position += count
            return Unit
        }

        fun bytes(count: Int): ByteArray? {
            if (count < 0 || position + count > data.size) {
                return null
            }
            val result = data.copyOfRange(position, position + count)
            position += count
            return result
        }

        fun unsignedLongLittleEndian(): Long? {
            if (position + 8 > data.size) {
                return null
            }
            var value = 0L
            for (index in 7 downTo 0) {
                value = (value shl 8) or
                    (data[position + index].toLong() and 0xffL)
            }
            position += 8
            return value
        }

        fun varint(): Long? {
            val marker = (singleByte() ?: return null).toInt() and 0xff
            return when (marker) {
                in 0x00..0xfc -> marker.toLong()
                0xfd -> {
                    val low = singleByte() ?: return null
                    val high = singleByte() ?: return null
                    low.toLong() or (high.toLong() shl 8)
                }
                0xfe -> {
                    var value = 0L
                    for (index in 0 until 4) {
                        val part = singleByte() ?: return null
                        value = value or (part.toLong() shl (8 * index))
                    }
                    value
                }
                else -> {
                    var value = 0L
                    for (index in 0 until 8) {
                        val part = singleByte() ?: return null
                        value = value or (part.toLong() shl (8 * index))
                    }
                    value
                }
            }
        }

        private fun singleByte(): Byte? {
            if (position >= data.size) {
                return null
            }
            val value = data[position]
            position += 1
            return value
        }
    }
}

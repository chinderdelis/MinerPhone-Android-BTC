package com.minerphone.original.core.mining

object Hex {
    fun decode(value: String): ByteArray {
        require(value.length % 2 == 0) { "hex length must be even" }
        return ByteArray(value.length / 2) { index ->
            value.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    fun encode(bytes: ByteArray): String {
        val output = StringBuilder(bytes.size * 2)
        for (byte in bytes) {
            output.append(HEX[(byte.toInt() shr 4) and 0x0f])
            output.append(HEX[byte.toInt() and 0x0f])
        }
        return output.toString()
    }

    fun decodeReversed(value: String): ByteArray = decode(value).reversedArray()

    fun uint32(value: String): Long = value.toLong(16) and 0xffffffffL

    private const val HEX = "0123456789abcdef"
}

package com.minerphone.original.core.crypto

import java.math.BigInteger

/**
 * Converts a public Bitcoin address into the scriptPubKey that receives
 * funds for it. Only the public address is used; no private key material
 * is involved anywhere. Returns null for unsupported or invalid input.
 *
 * Supported forms: Base58Check pay-to-public-key-hash and pay-to-script-hash,
 * plus Bech32 witness programs (versions 0 and 1) on the "bc"/"tb" HRPs.
 */
object AddressScript {

    fun forAddress(address: String): ByteArray? {
        val trimmed = address.trim()
        if (trimmed.isEmpty()) {
            return null
        }
        return base58Script(trimmed) ?: bech32Script(trimmed)
    }

    /**
     * Pool usernames are usually the bare address, sometimes with a worker
     * suffix after a dot. Try the whole string first, then the part before
     * the first dot.
     */
    fun forUsername(username: String): ByteArray? {
        val trimmed = username.trim()
        forAddress(trimmed)?.let { return it }
        val dot = trimmed.indexOf('.')
        if (dot > 0) {
            return forAddress(trimmed.substring(0, dot))
        }
        return null
    }

    private fun base58Script(address: String): ByteArray? {
        var leadingOnes = 0
        while (leadingOnes < address.length && address[leadingOnes] == '1') {
            leadingOnes += 1
        }

        var value = BigInteger.ZERO
        val radix = BigInteger.valueOf(58L)
        for (symbol in address) {
            val digit = BASE58_ALPHABET.indexOf(symbol)
            if (digit < 0) {
                return null
            }
            value = value.multiply(radix).add(BigInteger.valueOf(digit.toLong()))
        }

        val body = when {
            value.signum() == 0 -> ByteArray(0)
            else -> {
                val raw = value.toByteArray()
                if (raw.size > 1 && raw[0] == 0.toByte()) {
                    raw.copyOfRange(1, raw.size)
                } else {
                    raw
                }
            }
        }

        val decoded = ByteArray(leadingOnes + body.size)
        body.copyInto(decoded, destinationOffset = leadingOnes)
        if (decoded.size != 25) {
            return null
        }

        val payload = decoded.copyOfRange(0, 21)
        val expectedChecksum = Sha256.hashd(payload)
        for (index in 0 until 4) {
            if (expectedChecksum[index] != decoded[21 + index]) {
                return null
            }
        }

        val program = decoded.copyOfRange(1, 21)
        return when (decoded[0].toInt() and 0xff) {
            0x00 -> payToPublicKeyHashScript(program)
            0x05 -> payToScriptHashScript(program)
            else -> null
        }
    }

    private fun bech32Script(address: String): ByteArray? {
        val hasLower = address.any { it in 'a'..'z' }
        val hasUpper = address.any { it in 'A'..'Z' }
        if (hasLower && hasUpper) {
            return null
        }

        val lowered = address.lowercase()
        val separator = lowered.lastIndexOf('1')
        if (separator < 1) {
            return null
        }

        val humanReadablePart = lowered.substring(0, separator)
        if (humanReadablePart != "bc" && humanReadablePart != "tb") {
            return null
        }

        val encoded = lowered.substring(separator + 1)
        if (encoded.length < 6) {
            return null
        }

        val data = IntArray(encoded.length)
        for (index in encoded.indices) {
            val digit = BECH32_CHARSET.indexOf(encoded[index])
            if (digit < 0) {
                return null
            }
            data[index] = digit
        }

        if (!bech32ChecksumValid(humanReadablePart, data)) {
            return null
        }

        val payload = data.copyOfRange(0, data.size - 6)
        if (payload.isEmpty()) {
            return null
        }

        val witnessVersion = payload[0]
        val program = regroupBits(payload.copyOfRange(1, payload.size)) ?: return null

        return when {
            witnessVersion == 0 && program.size == 20 ->
                byteArrayOf(0, 20) + program
            witnessVersion == 0 && program.size == 32 ->
                byteArrayOf(0, 32) + program
            witnessVersion == 1 && program.size == 32 ->
                byteArrayOf(0x51, 32) + program
            else -> null
        }
    }

    private fun bech32ChecksumValid(hrp: String, data: IntArray): Boolean {
        val values = mutableListOf<Int>()
        for (symbol in hrp) {
            values.add(symbol.code ushr 5)
        }
        values.add(0)
        for (symbol in hrp) {
            values.add(symbol.code and 31)
        }
        values.addAll(data.toList())
        return polymod(values) == 1
    }

    private fun polymod(values: List<Int>): Int {
        var checksum = 1
        for (value in values) {
            val top = checksum ushr 25
            checksum = ((checksum and 0x1ffffff) shl 5) xor value
            for (index in GENERATORS.indices) {
                if ((top ushr index) and 1 != 0) {
                    checksum = checksum xor GENERATORS[index]
                }
            }
        }
        return checksum
    }

    private fun regroupBits(data: IntArray): ByteArray? {
        var accumulator = 0
        var bits = 0
        val result = mutableListOf<Byte>()

        for (value in data) {
            if (value < 0 || (value ushr 5) != 0) {
                return null
            }
            accumulator = (accumulator shl 5) or value
            bits += 5
            while (bits >= 8) {
                bits -= 8
                result.add((accumulator ushr bits).toByte())
            }
        }

        if (bits >= 5 || ((accumulator shl (8 - bits)) and 0xff) != 0) {
            return null
        }

        return result.toByteArray()
    }

    private fun payToPublicKeyHashScript(program: ByteArray): ByteArray =
        byteArrayOf(0x76, 0xa9.toByte(), 0x14) + program +
            byteArrayOf(0x88.toByte(), 0xac.toByte())

    private fun payToScriptHashScript(program: ByteArray): ByteArray =
        byteArrayOf(0xa9.toByte(), 0x14) + program + byteArrayOf(0x87.toByte())

    private const val BASE58_ALPHABET =
        "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"

    private const val BECH32_CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"

    private val GENERATORS = intArrayOf(
        0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3
    )
}

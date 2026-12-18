package com.minerphone.original.core.crypto

/**
 * Extracts a Bitcoin wallet username from scanned QR text. Accepts bare
 * addresses (with an optional pool worker suffix), BIP21 `bitcoin:` URIs,
 * JSON payloads with a wallet-like field and addresses embedded in plain
 * text. Every candidate is validated through [AddressScript], so bad
 * checksums are rejected.
 */
object WalletQrParser {

    private val JSON_KEYS = listOf("wallet", "address", "btc", "bitcoin", "login")
    private val TOKEN_SPLIT = Regex("[\\s,;\"'<>()\\[\\]{}]+")

    fun extractWallet(raw: String?): String? {
        if (raw == null) {
            return null
        }
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return null
        }
        if (trimmed.startsWith("{")) {
            for (key in JSON_KEYS) {
                val value = jsonStringValue(trimmed, key) ?: continue
                extractWallet(value)?.let { return it }
            }
        }
        val direct = normalize(trimmed)
        if (isValidWallet(direct)) {
            return direct
        }
        for (token in trimmed.split(TOKEN_SPLIT)) {
            val candidate = normalize(token)
            if (isValidWallet(candidate)) {
                return candidate
            }
        }
        return null
    }

    private fun isValidWallet(candidate: String): Boolean =
        candidate.isNotEmpty() && AddressScript.forUsername(candidate) != null

    private fun normalize(text: String): String {
        var candidate = text.trim().trim('"', '\'', ',', ';')
        if (candidate.regionMatches(0, "bitcoin:", 0, 8, ignoreCase = true)) {
            candidate = candidate.substring(8)
            if (candidate.startsWith("//")) {
                candidate = candidate.substring(2)
            }
            val query = candidate.indexOf('?')
            if (query >= 0) {
                candidate = candidate.substring(0, query)
            }
        }
        return candidate.trim()
    }

    private fun jsonStringValue(json: String, key: String): String? {
        val pattern = Regex(
            "\"$key\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\""
        )
        val match = pattern.find(json) ?: return null
        return match.groupValues[1]
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .trim()
            .ifEmpty { null }
    }
}

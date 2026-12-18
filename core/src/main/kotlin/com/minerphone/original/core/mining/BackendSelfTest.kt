package com.minerphone.original.core.mining

import com.minerphone.original.core.crypto.Sha256

data class SelfTestResult(
    val passed: Boolean,
    val backend: String,
    val detail: String
)

class BackendSelfTest(
    private val miner: Miner
) {
    fun run(): SelfTestResult {
        val nonce = 0x12345678
        val header = BitcoinHeader.build(
            version = 1,
            previousHash = ByteArray(32),
            merkleRoot = ByteArray(32),
            time = 0x5f5e1000L,
            bits = 0x1d00ffffL,
            nonce = 0L
        )
        BitcoinHeader.setNonce(header, nonce.toLong())

        val expected = Sha256.hashd(header)
        val actual = miner.hashHeader(header, nonce)
        if (!actual.contentEquals(expected)) {
            return SelfTestResult(
                passed = false,
                backend = miner.backendName(),
                detail = "header hash mismatch"
            )
        }

        val result = miner.mine(
            header = header,
            startNonce = nonce,
            step = 1,
            iterations = 1,
            target = ByteArray(32) { 0xff.toByte() }
        )

        if (result.nonce != nonce.toLong() || result.hashes != 1L) {
            return SelfTestResult(
                passed = false,
                backend = miner.backendName(),
                detail = "mine result mismatch"
            )
        }

        return SelfTestResult(
            passed = true,
            backend = miner.backendName(),
            detail = "SHA-256d and nonce range OK"
        )
    }
}

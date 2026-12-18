package com.minerphone.original.mining

import com.minerphone.original.core.mining.MineBatchResult
import com.minerphone.original.core.mining.Miner
import com.minerphone.original.nativebridge.Native

class NativeMiner(
    private val preferTriple: Boolean = false
) : Miner {
    override fun mine(
        header: ByteArray,
        startNonce: Int,
        step: Int,
        iterations: Int,
        target: ByteArray
    ): MineBatchResult {
        val result = if (preferTriple) {
            Native.mineTriple(
                header = header,
                startNonce = startNonce,
                step = step,
                iterations = iterations,
                target = target
            )
        } else {
            Native.mine(
                header = header,
                startNonce = startNonce,
                step = step,
                iterations = iterations,
                target = target
            )
        }

        return MineBatchResult(
            nonce = result[0].takeIf { it >= 0L },
            hashes = result[1]
        )
    }

    override fun hashHeader(header: ByteArray, nonce: Int): ByteArray =
        Native.sha256dHeader(header, nonce)

    override fun backendName(): String =
        if (preferTriple && Native.sha256Armv8Available()) {
            "armv8-sha2-3way"
        } else {
            Native.backend()
        }
}

package com.minerphone.original.core.mining

enum class MineBackendKind {
    CPU,
    GPU
}

data class MineBatchResult(
    val nonce: Long?,
    val hashes: Long,
    val backendKind: MineBackendKind = MineBackendKind.CPU
)

interface Miner {
    fun mine(
        header: ByteArray,
        startNonce: Int,
        step: Int,
        iterations: Int,
        target: ByteArray
    ): MineBatchResult

    fun hashHeader(header: ByteArray, nonce: Int): ByteArray

    fun backendName(): String
}

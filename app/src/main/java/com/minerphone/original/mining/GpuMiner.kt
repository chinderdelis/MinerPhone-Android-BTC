package com.minerphone.original.mining

import com.minerphone.original.core.mining.MineBackendKind
import com.minerphone.original.core.mining.MineBatchResult
import com.minerphone.original.core.mining.Miner
import com.minerphone.original.nativebridge.Native

/**
 * GPU miner (OpenCL where the system exposes it, otherwise OpenGL ES
 * compute). It runs on the engine's dedicated sidecar thread with its
 * own nonce partition, alongside the CPU workers; candidate hashes are
 * always recomputed on the CPU path in [hashHeader].
 */
class GpuMiner : Miner {
    override fun mine(
        header: ByteArray,
        startNonce: Int,
        step: Int,
        iterations: Int,
        target: ByteArray
    ): MineBatchResult {
        val result = Native.mineGpu(
            header = header,
            startNonce = startNonce,
            step = step,
            iterations = iterations,
            target = target
        )
        return MineBatchResult(
            nonce = result[0].takeIf { it >= 0L },
            hashes = result[1],
            backendKind = MineBackendKind.GPU
        )
    }

    override fun hashHeader(header: ByteArray, nonce: Int): ByteArray =
        Native.sha256dHeader(header, nonce)

    override fun backendName(): String = BACKEND_NAME

    companion object {
        const val BACKEND_NAME = "gpu-compute"
    }
}

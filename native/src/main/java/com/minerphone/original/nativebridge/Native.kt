package com.minerphone.original.nativebridge

object Native {
    init {
        System.loadLibrary("minerphone_original")
    }

    external fun version(): String

    external fun sha256Armv8Available(): Boolean

    external fun backend(): String

    external fun sha256d(input: ByteArray): ByteArray

    external fun mine(
        header: ByteArray,
        startNonce: Int,
        step: Int,
        iterations: Int,
        target: ByteArray
    ): LongArray

    external fun mineTriple(
        header: ByteArray,
        startNonce: Int,
        step: Int,
        iterations: Int,
        target: ByteArray
    ): LongArray

    external fun sha256dHeader(header: ByteArray, nonce: Int): ByteArray

    external fun sha256dHeaderPair(
        header: ByteArray,
        nonce0: Int,
        nonce1: Int
    ): Array<ByteArray>

    external fun sha256dHeaderTriple(
        header: ByteArray,
        nonce0: Int,
        nonce1: Int,
        nonce2: Int
    ): Array<ByteArray>

    external fun gpuAvailable(): Boolean

    external fun mineGpu(
        header: ByteArray,
        startNonce: Int,
        step: Int,
        iterations: Int,
        target: ByteArray
    ): LongArray

    external fun sha256dHeaderGpu(header: ByteArray, nonce: Int): ByteArray?
}

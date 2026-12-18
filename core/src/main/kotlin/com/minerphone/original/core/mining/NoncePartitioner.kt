package com.minerphone.original.core.mining

class NoncePartitioner(
    val workerIndex: Int,
    val workerCount: Int
) {
    init {
        require(workerCount > 0) { "workerCount must be positive" }
        require(workerIndex in 0 until workerCount) {
            "workerIndex must be in 0 until workerCount"
        }
    }

    fun nonceAt(sequence: Long): Long {
        require(sequence >= 0) { "sequence must be non-negative" }
        return (workerIndex.toLong() + sequence * workerCount) and UINT32_MASK
    }

    fun sequenceOf(nonce: Long): Long? {
        val value = nonce and UINT32_MASK
        val delta = (value - workerIndex) and UINT32_MASK
        return if (delta % workerCount == 0L) delta / workerCount else null
    }

    private companion object {
        const val UINT32_MASK = 0xffffffffL
    }
}

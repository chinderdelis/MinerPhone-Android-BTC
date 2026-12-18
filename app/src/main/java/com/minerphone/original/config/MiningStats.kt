package com.minerphone.original.config

data class MiningStats(
    val totalHashes: Long = 0L,
    val sharesSubmitted: Long = 0L,
    val sharesAccepted: Long = 0L,
    val sharesRejected: Long = 0L,
    val bestShareDifficulty: Double = 0.0,
    val blockCandidates: Long = 0L,
    val lastBlockCandidateNonce: Long? = null,
    val lastBlockCandidateAtMillis: Long? = null
)

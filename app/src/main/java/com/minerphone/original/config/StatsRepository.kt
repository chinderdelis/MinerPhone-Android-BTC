package com.minerphone.original.config

import android.content.Context

class StatsRepository(context: Context) {
    private val preferences = context.getSharedPreferences(
        "mining-stats",
        Context.MODE_PRIVATE
    )

    fun load(): MiningStats = MiningStats(
        totalHashes = preferences.getLong(KEY_TOTAL_HASHES, 0L),
        sharesSubmitted = preferences.getLong(KEY_SHARES_SUBMITTED, 0L),
        sharesAccepted = preferences.getLong(KEY_SHARES_ACCEPTED, 0L),
        sharesRejected = preferences.getLong(KEY_SHARES_REJECTED, 0L),
        bestShareDifficulty = Double.fromBits(
            preferences.getLong(KEY_BEST_SHARE_DIFFICULTY, 0L)
        ),
        blockCandidates = preferences.getLong(KEY_BLOCK_CANDIDATES, 0L),
        lastBlockCandidateNonce = preferences.getLong(
            KEY_LAST_BLOCK_NONCE,
            NO_VALUE
        ).takeIf { it != NO_VALUE },
        lastBlockCandidateAtMillis = preferences.getLong(
            KEY_LAST_BLOCK_AT,
            NO_VALUE
        ).takeIf { it != NO_VALUE }
    )

    fun save(stats: MiningStats) {
        preferences.edit()
            .putLong(KEY_TOTAL_HASHES, stats.totalHashes)
            .putLong(KEY_SHARES_SUBMITTED, stats.sharesSubmitted)
            .putLong(KEY_SHARES_ACCEPTED, stats.sharesAccepted)
            .putLong(KEY_SHARES_REJECTED, stats.sharesRejected)
            .putLong(
                KEY_BEST_SHARE_DIFFICULTY,
                stats.bestShareDifficulty.toBits()
            )
            .putLong(KEY_BLOCK_CANDIDATES, stats.blockCandidates)
            .putLong(KEY_LAST_BLOCK_NONCE, stats.lastBlockCandidateNonce ?: NO_VALUE)
            .putLong(KEY_LAST_BLOCK_AT, stats.lastBlockCandidateAtMillis ?: NO_VALUE)
            .apply()
    }

    private companion object {
        const val KEY_TOTAL_HASHES = "totalHashes"
        const val KEY_SHARES_SUBMITTED = "sharesSubmitted"
        const val KEY_SHARES_ACCEPTED = "sharesAccepted"
        const val KEY_SHARES_REJECTED = "sharesRejected"
        const val KEY_BEST_SHARE_DIFFICULTY = "bestShareDifficulty"
        const val KEY_BLOCK_CANDIDATES = "blockCandidates"
        const val KEY_LAST_BLOCK_NONCE = "lastBlockCandidateNonce"
        const val KEY_LAST_BLOCK_AT = "lastBlockCandidateAtMillis"
        const val NO_VALUE = Long.MIN_VALUE
    }
}

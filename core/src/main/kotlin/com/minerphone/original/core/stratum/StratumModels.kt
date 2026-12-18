package com.minerphone.original.core.stratum

import kotlinx.serialization.json.JsonElement

data class StratumJob(
    val jobId: String,
    val previousHash: String,
    val coinbase1: String,
    val coinbase2: String,
    val merkleBranches: List<String>,
    val version: String,
    val networkBits: String,
    val networkTime: String,
    val cleanJobs: Boolean
)

data class StratumSubscriptionDetail(
    val method: String,
    val subscriptionId: String
)

data class StratumSubscription(
    val extranonce1: String,
    val extranonce2Size: Int,
    val details: List<StratumSubscriptionDetail>
)

data class ShareSubmission(
    val jobId: String,
    val extranonce2: String,
    val networkTime: String,
    val nonce: String
)

data class ShareResult(
    val id: Long,
    val accepted: Boolean,
    val submission: ShareSubmission,
    val error: JsonElement?
)

sealed interface StratumEvent {
    data class Job(val job: StratumJob) : StratumEvent

    data class Difficulty(val difficulty: Double) : StratumEvent

    data class Extranonce(
        val extranonce1: String,
        val extranonce2Size: Int
    ) : StratumEvent

    data class Response(
        val id: Long?,
        val result: JsonElement?,
        val error: JsonElement?
    ) : StratumEvent

    data class Message(val text: String) : StratumEvent

    data class Notification(
        val method: String,
        val params: JsonElement?
    ) : StratumEvent

    data class Malformed(
        val line: String,
        val error: String
    ) : StratumEvent
}

package com.minerphone.original.core.stratum

import com.minerphone.original.core.mining.Target
import java.math.BigInteger

class StratumSession(
    private val username: String,
    private val password: String,
    private val userAgent: String = "MinerPhoneR2/0.2.0-r2",
    private val suggestedDifficulty: Double? = null,
    private val send: (String) -> Unit,
    private val onShareResult: (ShareResult) -> Unit = {}
) {
    enum class State {
        DISCONNECTED,
        SUBSCRIBING,
        AUTHORIZING,
        READY,
        FAILED
    }

    @Volatile
    var state: State = State.DISCONNECTED
        private set

    @Volatile
    var subscription: StratumSubscription? = null
        private set

    @Volatile
    var difficulty: Double? = null
        private set

    @Volatile
    var target: BigInteger? = null
        private set

    @Volatile
    var currentJob: StratumJob? = null
        private set

    var jobsReceived: Long = 0L
        private set

    @Volatile
    var lastMessage: String? = null
        private set

    var sharesSubmitted: Long = 0L
        private set

    var sharesAccepted: Long = 0L
        private set

    var sharesRejected: Long = 0L
        private set

    private val pendingShares = mutableMapOf<Long, ShareSubmission>()

    private var nextRequestId = 1L
    private var subscribeId: Long? = null
    private var authorizeId: Long? = null

    val isReady: Boolean
        get() = state == State.READY

    @Synchronized
    fun onConnected() {
        state = State.SUBSCRIBING
        subscription = null
        difficulty = null
        target = null
        currentJob = null
        jobsReceived = 0L
        lastMessage = null
        sharesSubmitted = 0L
        sharesAccepted = 0L
        sharesRejected = 0L
        pendingShares.clear()
        nextRequestId = 1L

        val id = nextId()
        subscribeId = id
        send(StratumProtocol.subscribe(id, userAgent))
    }

    @Synchronized
    fun onDisconnected() {
        state = State.DISCONNECTED
        currentJob = null
    }

    @Synchronized
    fun onEvent(event: StratumEvent) {
        when (event) {
            is StratumEvent.Response -> handleResponse(event)
            is StratumEvent.Job -> handleJob(event.job)
            is StratumEvent.Difficulty -> handleDifficulty(event.difficulty)
            is StratumEvent.Extranonce -> handleExtranonce(event)
            is StratumEvent.Message -> lastMessage = event.text
            is StratumEvent.Malformed -> {
                lastMessage = "Malformed message: ${event.error}"
            }
            is StratumEvent.Notification -> {
                lastMessage = "Notification: ${event.method}"
            }
        }
    }

    @Synchronized
    fun submit(
        jobId: String,
        extranonce2: String,
        networkTime: String,
        nonce: String
    ): Long? {
        if (!isReady) {
            return null
        }

        val id = nextId()
        val submission = ShareSubmission(
            jobId = jobId,
            extranonce2 = extranonce2,
            networkTime = networkTime,
            nonce = nonce
        )
        pendingShares[id] = submission
        while (pendingShares.size > MAX_PENDING_SHARES) {
            pendingShares.remove(pendingShares.keys.first())
        }
        sharesSubmitted += 1
        send(
            StratumProtocol.submit(
                id = id,
                username = username,
                jobId = jobId,
                extranonce2 = extranonce2,
                networkTime = networkTime,
                nonce = nonce
            )
        )
        return id
    }

    @Synchronized
    fun submit(
        extranonce2: String,
        networkTime: String,
        nonce: String
    ): Long? {
        val job = currentJob ?: return null
        return submit(job.jobId, extranonce2, networkTime, nonce)
    }

    private fun handleResponse(response: StratumEvent.Response) {
        val pending = response.id?.let(pendingShares::remove)
        if (pending != null) {
            handleShareResponse(response, pending)
            return
        }

        when (response.id) {
            subscribeId -> handleSubscribeResponse(response)
            authorizeId -> handleAuthorizeResponse(response)
            null -> lastMessage = "Unmatched response: ${response.result}"
            else -> lastMessage = "Response ${response.id}: ${response.result}"
        }
    }

    private fun handleSubscribeResponse(response: StratumEvent.Response) {
        if (!StratumProtocol.isSuccess(response)) {
            fail("subscribe rejected")
            return
        }

        val parsed = StratumProtocol.parseSubscription(response.result)
        if (parsed == null) {
            fail("invalid subscribe result")
            return
        }

        subscription = parsed
        state = State.AUTHORIZING
        val id = nextId()
        authorizeId = id
        send(StratumProtocol.authorize(id, username, password))
    }

    private fun handleAuthorizeResponse(response: StratumEvent.Response) {
        if (!StratumProtocol.isSuccess(response) ||
            StratumProtocol.parseBooleanResult(response.result) != true
        ) {
            fail("authorize rejected")
            return
        }

        state = State.READY
        lastMessage = "authorized"

        suggestedDifficulty?.takeIf { it > 0.0 }?.let { value ->
            send(StratumProtocol.suggestDifficulty(nextId(), value))
        }
    }

    private fun handleShareResponse(
        response: StratumEvent.Response,
        submission: ShareSubmission
    ) {
        val accepted = StratumProtocol.isSuccess(response) &&
            StratumProtocol.parseBooleanResult(response.result) == true

        if (accepted) {
            sharesAccepted += 1
            lastMessage = "share accepted"
        } else {
            sharesRejected += 1
            lastMessage = "share rejected"
        }

        onShareResult(
            ShareResult(
                id = response.id ?: -1L,
                accepted = accepted,
                submission = submission,
                error = response.error
            )
        )
    }

    private fun handleJob(job: StratumJob) {
        currentJob = job
        jobsReceived += 1
        lastMessage = "job ${job.jobId}"
    }

    private fun handleDifficulty(value: Double) {
        difficulty = value
        target = runCatching { Target.fromDifficulty(value) }.getOrNull()
        lastMessage = "difficulty $value"
    }

    private fun handleExtranonce(event: StratumEvent.Extranonce) {
        subscription = subscription?.copy(
            extranonce1 = event.extranonce1,
            extranonce2Size = event.extranonce2Size
        ) ?: StratumSubscription(
            extranonce1 = event.extranonce1,
            extranonce2Size = event.extranonce2Size,
            details = emptyList()
        )
        lastMessage = "extranonce ${event.extranonce1}"
    }

    private fun fail(message: String) {
        state = State.FAILED
        lastMessage = message
    }

    private fun nextId(): Long = nextRequestId++

    private companion object {
        const val MAX_PENDING_SHARES = 256
    }
}

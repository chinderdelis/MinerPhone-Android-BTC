package com.minerphone.original.core.mining

import com.minerphone.original.core.stratum.ShareResult
import com.minerphone.original.core.stratum.StratumClient
import com.minerphone.original.core.stratum.StratumEvent
import com.minerphone.original.core.stratum.StratumJob
import com.minerphone.original.core.stratum.StratumSession
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class MiningCoordinator(
    private val miner: Miner,
    private val sidecarMiner: Miner? = null,
    private val sidecarGate: () -> Boolean = { true },
    private val listener: Listener,
    workerCount: Int,
    private val userAgent: String = "MinerPhoneR2/0.2.0-r2",
    private val suggestedDifficulty: Double? = null,
    private val batchIterations: Int = 65_536,
    private val statsIntervalMillis: Long = 1_000,
    private val reconnectDelayMillis: Long = 5_000,
    private val watchdogIntervalMillis: Long = 30_000,
    private val poolSilenceTimeoutMillis: Long = 600_000,
    private val hashStallTimeoutMillis: Long = 120_000,
    private val maxReconnectDelayMillis: Long = 300_000,
    private val workerThreadCustomizer: () -> Unit = {},
    private val payoutScript: ByteArray? = null,
    private val minimumPayoutShare: Double = 0.98
) {
    data class Config(
        val host: String,
        val port: Int,
        val username: String,
        val password: String,
        val backupHost: String? = null,
        val backupPort: Int = 0,
        val backupPassword: String? = null
    )

    enum class ConnectionState {
        DISCONNECTED,
        CONNECTING,
        SUBSCRIBING,
        AUTHORIZING,
        READY,
        MINING,
        FAILED
    }

    data class Status(
        val connection: ConnectionState = ConnectionState.DISCONNECTED,
        val hashesPerSecond: Double = 0.0,
        val totalHashes: Long = 0L,
        val activeWorkers: Int = 0,
        val configuredWorkers: Int = 0,
        val difficulty: Double? = null,
        val jobId: String? = null,
        val lastMessage: String? = null,
        val backend: String = "",
        val paused: Boolean = false,
        val sharesSubmitted: Long = 0L,
        val sharesAccepted: Long = 0L,
        val sharesRejected: Long = 0L,
        val bestShareDifficulty: Double = 0.0,
        val blockCandidates: Long = 0L,
        val lastBlockCandidateNonce: Long? = null,
        val usingBackup: Boolean = false,
        val workerRates: List<Double> = emptyList(),
        val sessionStartedAtMillis: Long? = null,
        val pauseReason: String? = null,
        val pauseUntilMillis: Long? = null,
        val cpuHashesPerSecond: Double = 0.0,
        val gpuHashesPerSecond: Double = 0.0
    )

    interface Listener {
        fun onStatus(status: Status)

        fun onCandidate(job: MiningJob, nonce: Long, hash: ByteArray)

        fun onShareSubmitted(id: Long, job: MiningJob, nonce: Long)

        fun onShareResult(result: ShareResult) = Unit

        fun onBlockCandidate(job: MiningJob, nonce: Long, hash: ByteArray) = Unit

        fun onError(error: Throwable)
    }

    private data class Endpoint(
        val host: String,
        val port: Int,
        val backup: Boolean
    )

    private val engineListener = object : MiningEngine.Listener {
        override fun onStats(stats: MiningEngine.Stats) {
            if (stats.totalHashes != lastObservedHashes ||
                stats.hashesPerSecond > 0.0
            ) {
                lastHashAtMillis = System.currentTimeMillis()
                lastObservedHashes = stats.totalHashes
            }
            updateStatus { current ->
                current.copy(
                    hashesPerSecond = stats.hashesPerSecond,
                    totalHashes = stats.totalHashes,
                    activeWorkers = stats.activeWorkers,
                    configuredWorkers = workerCount,
                    workerRates = stats.workerHashesPerSecond,
                    cpuHashesPerSecond = stats.cpuHashesPerSecond,
                    gpuHashesPerSecond = stats.gpuHashesPerSecond
                )
            }
        }

        override fun onCandidate(job: MiningJob, nonce: Long, hash: ByteArray) {
            handleCandidate(job, nonce, hash)
        }

        override fun onExhausted(job: MiningJob): MiningJob? = rollExtranonce(job)

        override fun onWorkerFailure(workerIndex: Int, error: Throwable) {
            listener.onError(error)
            updateStatus { current ->
                current.copy(lastMessage = "worker $workerIndex: ${error.message}")
            }
        }
    }

    private val engine = MiningEngine(
        miner = miner,
        sidecarMiner = sidecarMiner,
        sidecarGate = sidecarGate,
        listener = engineListener,
        batchIterations = batchIterations,
        statsIntervalMillis = statsIntervalMillis,
        workerThreadCustomizer = workerThreadCustomizer
    )

    @Volatile
    private var status = Status(
        backend = if (sidecarMiner != null) {
            "${miner.backendName()}+${sidecarMiner.backendName()}"
        } else {
            miner.backendName()
        }
    )

    private val statusLock = Any()

    private var client: StratumClient? = null
    private var session: StratumSession? = null

    @Volatile
    private var workerCount = workerCount

    @Volatile
    private var currentMiningJob: MiningJob? = null

    @Volatile
    private var stopped = true

    @Volatile
    private var config: Config? = null

    @Volatile
    private var usingBackup = false

    @Volatile
    private var reconnectAttempts = 0

    private val extranonceCounter = AtomicLong(0)
    private val jobLock = Any()
    private var consecutiveFailures = 0
    private val connectionGeneration = AtomicInteger(0)
    private val reconnectGeneration = AtomicInteger(0)
    private val reconnectScheduled = AtomicBoolean(false)
    private val pauseReasons = mutableSetOf<String>()
    private val pauseLock = Any()

    private val watchdogPolicy = WatchdogPolicy(
        WatchdogConfig(
            poolSilenceTimeoutMillis = poolSilenceTimeoutMillis,
            hashStallTimeoutMillis = hashStallTimeoutMillis
        )
    )
    private val watchdogRunning = AtomicBoolean(false)
    private var watchdogThread: Thread? = null

    @Volatile
    private var lastPoolEventAtMillis = 0L

    @Volatile
    private var lastHashAtMillis = 0L

    @Volatile
    private var lastObservedHashes = 0L

    init {
        require(workerCount > 0) { "workerCount must be positive" }
        require(reconnectDelayMillis >= 0) {
            "reconnectDelayMillis must be non-negative"
        }
        require(watchdogIntervalMillis > 0) {
            "watchdogIntervalMillis must be positive"
        }
        require(minimumPayoutShare in 0.0..1.0) {
            "minimumPayoutShare must be within 0.0..1.0"
        }
    }

    val statusSnapshot: Status
        get() = status

    fun start(config: Config) {
        stop()

        this.config = config
        stopped = false
        usingBackup = false
        reconnectAttempts = 0
        consecutiveFailures = 0

        val now = System.currentTimeMillis()
        lastPoolEventAtMillis = now
        lastHashAtMillis = now
        lastObservedHashes = 0L

        updateStatus { current ->
            current.copy(
                sessionStartedAtMillis = now,
                configuredWorkers = workerCount
            )
        }

        connect(primaryEndpoint(config))
        startWatchdog()
    }

    fun stop() {
        stopped = true
        stopWatchdog()
        connectionGeneration.incrementAndGet()
        reconnectGeneration.incrementAndGet()
        reconnectScheduled.set(false)
        config = null

        engine.stop()
        client?.close()
        client = null
        session?.onDisconnected()
        session = null
        currentMiningJob = null
        synchronized(pauseLock) {
            pauseReasons.clear()
        }

        updateStatus { current ->
            current.copy(
                connection = ConnectionState.DISCONNECTED,
                totalHashes = engine.totalHashesSnapshot,
                activeWorkers = 0,
                hashesPerSecond = 0.0,
                cpuHashesPerSecond = 0.0,
                gpuHashesPerSecond = 0.0,
                paused = false,
                pauseReason = null,
                pauseUntilMillis = null,
                usingBackup = false,
                workerRates = emptyList(),
                sessionStartedAtMillis = null,
                lastMessage = "stopped"
            )
        }
    }

    fun setWorkerCount(count: Int) {
        require(count > 0) { "workerCount must be positive" }
        workerCount = count

        engine.setWorkerCount(count)

        updateStatus { current ->
            current.copy(
                configuredWorkers = count,
                activeWorkers = if (engine.state == MiningEngine.State.STOPPED) {
                    0
                } else {
                    engine.activeWorkersSnapshot
                }
            )
        }
    }

    fun pause(reason: String = "manual", untilMillis: Long? = null) {
        synchronized(pauseLock) {
            pauseReasons.add(reason)
        }
        engine.pause()
        updateStatus { current ->
            current.copy(
                paused = true,
                pauseReason = reason,
                pauseUntilMillis = untilMillis,
                lastMessage = "paused: $reason"
            )
        }
    }

    fun resume(reason: String = "manual") {
        val shouldRun: Boolean
        synchronized(pauseLock) {
            pauseReasons.remove(reason)
            shouldRun = pauseReasons.isEmpty()
        }

        if (!shouldRun) {
            val remaining = synchronized(pauseLock) {
                pauseReasons.firstOrNull()
            }
            updateStatus { current ->
                current.copy(
                    paused = true,
                    pauseReason = remaining ?: reason,
                    pauseUntilMillis = null,
                    lastMessage = "paused: ${remaining ?: reason}"
                )
            }
            return
        }

        val job = currentMiningJob
        if (job != null && !stopped) {
            engine.start(
                job,
                workerCount,
                resetHashes = engine.state == MiningEngine.State.STOPPED
            )
        } else {
            engine.resume()
        }

        updateStatus { current ->
            current.copy(
                paused = false,
                pauseReason = null,
                pauseUntilMillis = null,
                configuredWorkers = workerCount,
                activeWorkers = engine.activeWorkersSnapshot,
                lastMessage = "resumed"
            )
        }
    }

    private fun connect(endpoint: Endpoint) {
        val activeConfig = config ?: return
        if (stopped) {
            return
        }

        val generation = connectionGeneration.incrementAndGet()
        val nextSession = StratumSession(
            username = activeConfig.username,
            password = passwordFor(endpoint, activeConfig),
            userAgent = userAgent,
            suggestedDifficulty = suggestedDifficulty,
            send = { line -> client?.send(line) ?: error("client not connected") },
            onShareResult = ::handleShareResult
        )
        session = nextSession

        val nextClient = StratumClient(
            host = endpoint.host,
            port = endpoint.port,
            listener = object : StratumClient.Listener {
                override fun onConnected() {
                    if (generation != connectionGeneration.get()) {
                        return
                    }
                    lastPoolEventAtMillis = System.currentTimeMillis()
                    nextSession.onConnected()
                    syncStatusFromSession()
                }

                override fun onEvent(event: StratumEvent) {
                    if (generation != connectionGeneration.get()) {
                        return
                    }

                    lastPoolEventAtMillis = System.currentTimeMillis()
                    nextSession.onEvent(event)

                    if (nextSession.state == StratumSession.State.FAILED) {
                        syncStatusFromSession()
                        client?.close()
                        return
                    }

                    if (nextSession.state == StratumSession.State.READY) {
                        reconnectAttempts = 0
                    }

                    when (event) {
                        is StratumEvent.Job -> handleNewJob(event.job)
                        is StratumEvent.Difficulty -> handleDifficulty()
                        else -> syncStatusFromSession()
                    }
                }

                override fun onDisconnected(cause: Throwable?) {
                    if (generation != connectionGeneration.get()) {
                        return
                    }

                    nextSession.onDisconnected()
                    engine.stop()
                    currentMiningJob = null

                    updateStatus { current ->
                        current.copy(
                            connection = ConnectionState.DISCONNECTED,
                            activeWorkers = 0,
                            hashesPerSecond = 0.0,
                            cpuHashesPerSecond = 0.0,
                            gpuHashesPerSecond = 0.0,
                            paused = false,
                            workerRates = emptyList(),
                            lastMessage = cause?.message ?: "disconnected"
                        )
                    }

                    if (!stopped) {
                        scheduleReconnect(cause)
                    }
                }
            }
        )
        client = nextClient

        updateStatus { current ->
            current.copy(
                connection = ConnectionState.CONNECTING,
                activeWorkers = 0,
                hashesPerSecond = 0.0,
                cpuHashesPerSecond = 0.0,
                gpuHashesPerSecond = 0.0,
                paused = false,
                usingBackup = endpoint.backup,
                lastMessage = "connecting to ${endpoint.host}:${endpoint.port}"
            )
        }
        nextClient.connect()
    }

    private fun scheduleReconnect(cause: Throwable?) {
        if (stopped) {
            return
        }
        if (!reconnectScheduled.compareAndSet(false, true)) {
            return
        }

        val activeConfig = config ?: run {
            reconnectScheduled.set(false)
            return
        }

        reconnectAttempts += 1
        consecutiveFailures += 1
        val delayMillis = (reconnectDelayMillis shl
            (consecutiveFailures - 1).coerceIn(0, 10))
            .coerceAtMost(maxOf(maxReconnectDelayMillis, reconnectDelayMillis))
        val endpoint = chooseEndpoint(activeConfig)
        val generation = reconnectGeneration.incrementAndGet()

        updateStatus { current ->
            current.copy(
                connection = ConnectionState.CONNECTING,
                activeWorkers = 0,
                hashesPerSecond = 0.0,
                cpuHashesPerSecond = 0.0,
                gpuHashesPerSecond = 0.0,
                paused = false,
                usingBackup = endpoint.backup,
                lastMessage = buildString {
                    append(cause?.message ?: "disconnected")
                    append("; reconnecting to ")
                    append(endpoint.host)
                    append(":")
                    append(endpoint.port)
                    append(" in ")
                    append(delayMillis / 1_000)
                    append(" s")
                }
            )
        }

        thread(
            start = true,
            isDaemon = true,
            name = "stratum-reconnect"
        ) {
            try {
                Thread.sleep(delayMillis)
            } catch (_: InterruptedException) {
                return@thread
            }

            reconnectScheduled.set(false)

            if (stopped || reconnectGeneration.get() != generation) {
                return@thread
            }

            connect(endpoint)
        }
    }

    private fun passwordFor(endpoint: Endpoint, activeConfig: Config): String {
        if (!endpoint.backup) {
            return activeConfig.password
        }
        return activeConfig.backupPassword
            ?.takeIf { it.isNotBlank() }
            ?: activeConfig.password
    }

    private fun chooseEndpoint(activeConfig: Config): Endpoint {
        val backupHost = activeConfig.backupHost?.takeIf { it.isNotBlank() }
            ?: return primaryEndpoint(activeConfig)
        val backupPort = activeConfig.backupPort
            .takeIf { it in 1..65535 }
            ?: activeConfig.port

        if (usingBackup) {
            if (reconnectAttempts >= FAILURES_PER_ENDPOINT) {
                usingBackup = false
                reconnectAttempts = 0
                return primaryEndpoint(activeConfig)
            }
            return Endpoint(backupHost, backupPort, backup = true)
        }

        if (reconnectAttempts >= FAILURES_PER_ENDPOINT) {
            usingBackup = true
            reconnectAttempts = 0
            return Endpoint(backupHost, backupPort, backup = true)
        }

        return primaryEndpoint(activeConfig)
    }

    private fun primaryEndpoint(activeConfig: Config): Endpoint =
        Endpoint(activeConfig.host, activeConfig.port, backup = false)

    private fun handleNewJob(job: StratumJob) {
        val active = session ?: return
        val subscription = active.subscription ?: return
        val target = active.target ?: return

        val miningJob = buildJob(
            job, subscription.extranonce1, subscription.extranonce2Size, target
        ) ?: return

        payoutScript?.let { script ->
            val payout = CoinbasePayouts.evaluate(miningJob.coinbase, script)
            if (!payout.meetsMinimum(minimumPayoutShare)) {
                currentMiningJob = null
                engine.stop()
                val pausedNow = synchronized(pauseLock) {
                    pauseReasons.isNotEmpty()
                }
                updateStatus { current ->
                    current.copy(
                        connection = ConnectionState.READY,
                        difficulty = active.difficulty,
                        jobId = job.jobId,
                        activeWorkers = 0,
                        hashesPerSecond = 0.0,
                        cpuHashesPerSecond = 0.0,
                        gpuHashesPerSecond = 0.0,
                        paused = pausedNow,
                        usingBackup = usingBackup,
                        lastMessage = when {
                            !payout.parsed ->
                                "payout unverifiable; refusing job"
                            payout.userSatoshis == 0L ->
                                "job does not pay your address; refusing"
                            else ->
                                "payout share below minimum; refusing job"
                        }
                    )
                }
                return
            }
        }

        synchronized(jobLock) { currentMiningJob = miningJob }


        reconnectAttempts = 0
        consecutiveFailures = 0
        lastHashAtMillis = System.currentTimeMillis()
        lastObservedHashes = engine.totalHashesSnapshot

        val paused = synchronized(pauseLock) { pauseReasons.isNotEmpty() }
        if (!paused) {
            if (engine.state == MiningEngine.State.STOPPED) {
                engine.start(miningJob, workerCount)
            } else {
                engine.updateJob(miningJob)
            }
        }

        updateStatus { current ->
            current.copy(
                connection = ConnectionState.MINING,
                difficulty = active.difficulty,
                jobId = job.jobId,
                totalHashes = engine.totalHashesSnapshot,
                configuredWorkers = workerCount,
                activeWorkers = if (paused) 0 else engine.activeWorkersSnapshot,
                paused = paused,
                pauseReason = if (paused) {
                    synchronized(pauseLock) { pauseReasons.firstOrNull() }
                } else {
                    null
                },
                usingBackup = usingBackup,
                lastMessage = active.lastMessage
            )
        }
    }

    private fun buildJob(
        job: StratumJob,
        extranonce1: String,
        extranonce2Size: Int,
        target: BigInteger
    ): MiningJob? = try {
        MiningJob.from(
            job = job,
            extranonce1 = extranonce1,
            extranonce2 = Extranonce2.encode(
                value = extranonceCounter.getAndIncrement(),
                sizeBytes = extranonce2Size
            ),
            target = target
        )
    } catch (error: Throwable) {
        listener.onError(error)
        null
    }

    private fun rollExtranonce(exhausted: MiningJob): MiningJob? =
        synchronized(jobLock) {
            val current = currentMiningJob ?: return null
            if (current !== exhausted) {
                return current
            }
            val size = session?.subscription?.extranonce2Size ?: return null
            buildJob(current.source, current.extranonce1, size, current.target)
                ?.also { currentMiningJob = it }
        }

    private fun handleDifficulty() {
        val job = session?.currentJob
        if (job != null) {
            handleNewJob(job)
        } else {
            syncStatusFromSession()
        }
    }

    private fun handleCandidate(job: MiningJob, nonce: Long, hash: ByteArray) {
        listener.onCandidate(job, nonce, hash)

        if (job.isBlockCandidate(hash)) {
            updateStatus { current ->
                current.copy(
                    blockCandidates = current.blockCandidates + 1,
                    lastBlockCandidateNonce = nonce,
                    lastMessage = "block candidate; pool confirmation required"
                )
            }
            listener.onBlockCandidate(job, nonce, hash)
        }

        val activeSession = session
        if (activeSession == null || !activeSession.isReady) {
            listener.onError(IllegalStateException("share not submitted"))
            return
        }

        val shareDifficulty = Target.difficultyForHash(hash)
        updateStatus { current ->
            current.copy(
                sharesSubmitted = current.sharesSubmitted + 1,
                bestShareDifficulty = maxOf(
                    current.bestShareDifficulty,
                    shareDifficulty
                )
            )
        }

        val id = runCatching {
            activeSession.submit(
                jobId = job.jobId,
                extranonce2 = job.extranonce2,
                networkTime = job.networkTime,
                nonce = MiningJob.nonceHex(nonce)
            )
        }.getOrNull()

        if (id == null) {
            listener.onError(IllegalStateException("share not submitted"))
        } else {
            listener.onShareSubmitted(id, job, nonce)
        }
    }

    private fun handleShareResult(result: ShareResult) {
        updateStatus { current ->
            current.copy(
                sharesAccepted = current.sharesAccepted +
                    if (result.accepted) 1 else 0,
                sharesRejected = current.sharesRejected +
                    if (result.accepted) 0 else 1,
                lastMessage = if (result.accepted) {
                    "share accepted"
                } else {
                    "share rejected"
                }
            )
        }
        listener.onShareResult(result)
    }

    private fun syncStatusFromSession() {
        val active = session ?: return
        val connection = when (active.state) {
            StratumSession.State.DISCONNECTED -> ConnectionState.DISCONNECTED
            StratumSession.State.SUBSCRIBING -> ConnectionState.SUBSCRIBING
            StratumSession.State.AUTHORIZING -> ConnectionState.AUTHORIZING
            StratumSession.State.READY -> ConnectionState.READY
            StratumSession.State.FAILED -> ConnectionState.FAILED
        }

        updateStatus { current ->
            // Pool messages must not demote a running miner back to "ready".
            val keepMining = connection == ConnectionState.READY &&
                current.connection == ConnectionState.MINING
            current.copy(
                connection = if (keepMining) ConnectionState.MINING else connection,
                difficulty = active.difficulty,
                jobId = active.currentJob?.jobId,
                lastMessage = active.lastMessage
            )
        }
    }

    private fun startWatchdog() {
        watchdogRunning.set(true)
        watchdogThread = thread(
            start = true,
            isDaemon = true,
            name = "mining-watchdog"
        ) {
            watchdogLoop()
        }
    }

    private fun stopWatchdog() {
        watchdogRunning.set(false)
        watchdogThread?.interrupt()
        watchdogThread?.join(1_000)
        watchdogThread = null
    }

    private fun watchdogLoop() {
        while (watchdogRunning.get()) {
            try {
                Thread.sleep(watchdogIntervalMillis)
            } catch (_: InterruptedException) {
                return
            }

            if (!watchdogRunning.get() || stopped) {
                return
            }

            val now = System.currentTimeMillis()
            val current = statusSnapshot
            val connection = current.connection
            val poolConnected = connection == ConnectionState.READY ||
                connection == ConnectionState.MINING ||
                connection == ConnectionState.SUBSCRIBING ||
                connection == ConnectionState.AUTHORIZING
            val mining = connection == ConnectionState.MINING &&
                engine.state == MiningEngine.State.RUNNING

            val action = watchdogPolicy.evaluate(
                nowMillis = now,
                state = WatchdogState(
                    poolConnected = poolConnected,
                    mining = mining,
                    paused = current.paused,
                    lastPoolEventAtMillis = lastPoolEventAtMillis,
                    lastHashAtMillis = lastHashAtMillis
                )
            )

            when (action) {
                WatchdogAction.None -> Unit

                WatchdogAction.ReconnectPool -> {
                    updateStatus { status ->
                        status.copy(lastMessage = "pool silent; reconnecting")
                    }
                    client?.close()
                }

                WatchdogAction.RestartMining -> {
                    if (currentMiningJob != null) {
                        engine.restartWorkers()
                        lastHashAtMillis = now
                        updateStatus { status ->
                            status.copy(
                                activeWorkers = engine.activeWorkersSnapshot,
                                lastMessage = "watchdog restarted stalled workers"
                            )
                        }
                    }
                }
            }
        }
    }

    private fun updateStatus(transform: (Status) -> Status) {
        val next = synchronized(statusLock) {
            val updated = transform(status)
            status = updated
            updated
        }
        listener.onStatus(next)
    }

    private companion object {
        const val FAILURES_PER_ENDPOINT = 2
    }
}

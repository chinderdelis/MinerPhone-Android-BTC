package com.minerphone.original.core.mining

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/**
 * Workers take consecutive nonce chunks from a cursor that belongs to the job,
 * so restarting or resizing the pool never scans a range twice. No call joins a
 * thread: retired workers leave after their current batch.
 */
class MiningEngine(
    private val miner: Miner,
    // Extra miner (the GPU) on its own thread; it takes chunks from the same
    // cursor, so it never repeats or displaces CPU work.
    private val sidecarMiner: Miner? = null,
    // While it returns false the sidecar idles, leaving the CPU workers alone.
    private val sidecarGate: () -> Boolean = { true },
    private val listener: Listener,
    private val batchIterations: Int = 65_536,
    private val statsIntervalMillis: Long = 1_000,
    private val nonceSpace: Long = NONCE_SPACE,
    private val sidecarBatchIterations: Int = 262_144,
    private val workerThreadCustomizer: () -> Unit = {}
) {
    enum class State {
        STOPPED,
        RUNNING,
        PAUSED
    }

    data class Stats(
        val totalHashes: Long,
        val hashesPerSecond: Double,
        val activeWorkers: Int,
        val workerHashesPerSecond: List<Double> = emptyList(),
        val cpuHashesPerSecond: Double = 0.0,
        val gpuHashesPerSecond: Double = 0.0
    )

    interface Listener {
        fun onStats(stats: Stats)

        fun onCandidate(job: MiningJob, nonce: Long, hash: ByteArray)

        fun onWorkerFailure(workerIndex: Int, error: Throwable)

        /** Returns fresh work once every nonce of [job] has been handed out. */
        fun onExhausted(job: MiningJob): MiningJob? = null
    }

    private class Work(val job: MiningJob) {
        val cursor = AtomicLong(0)
    }

    private class Worker(val index: Int, val miner: Miner, val sidecar: Boolean) {
        val hashes = AtomicLong(0)

        @Volatile
        var retired = false
        var thread: Thread? = null
    }

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val totalHashes = AtomicLong(0)
    private val workers = mutableListOf<Worker>()
    private var sidecarWorker: Worker? = null
    private val gpuHashes = AtomicLong(0)
    private var statsThread: Thread? = null

    @Volatile
    private var running = false

    @Volatile
    private var paused = false

    @Volatile
    private var work: Work? = null

    init {
        require(batchIterations > 0) { "batchIterations must be positive" }
        require(statsIntervalMillis > 0) { "statsIntervalMillis must be positive" }
        require(nonceSpace > 0) { "nonceSpace must be positive" }
    }

    val state: State
        get() = when {
            !running -> State.STOPPED
            paused -> State.PAUSED
            else -> State.RUNNING
        }

    val totalHashesSnapshot: Long
        get() = totalHashes.get()

    val gpuHashesSnapshot: Long
        get() = gpuHashes.get()

    val activeWorkersSnapshot: Int
        get() = lock.withLock { workers.size }

    fun start(
        job: MiningJob,
        workerCount: Int,
        resetHashes: Boolean = true
    ) {
        require(workerCount > 0) { "workerCount must be positive" }

        lock.withLock {
            setJobLocked(job)
            if (resetHashes) {
                totalHashes.set(0)
                gpuHashes.set(0)
            }
            paused = false
            if (!running) {
                running = true
                statsThread = thread(isDaemon = true, name = "miner-stats") {
                    statsLoop()
                }
            }
            resizeLocked(workerCount)
            startSidecarLocked()
            changed.signalAll()
        }
    }

    fun updateJob(job: MiningJob) {
        lock.withLock { setJobLocked(job) }
    }

    fun setWorkerCount(workerCount: Int) {
        require(workerCount > 0) { "workerCount must be positive" }
        lock.withLock {
            if (running) {
                resizeLocked(workerCount)
                changed.signalAll()
            }
        }
    }

    /** Replaces every worker thread, keeping the job cursor. */
    fun restartWorkers() {
        lock.withLock {
            val count = workers.size
            if (!running || count == 0) {
                return
            }
            resizeLocked(0)
            resizeLocked(count)
            retireSidecarLocked()
            startSidecarLocked()
            changed.signalAll()
        }
    }

    fun pause() {
        lock.withLock {
            if (running) {
                paused = true
            }
        }
    }

    fun resume() {
        lock.withLock {
            paused = false
            changed.signalAll()
        }
    }

    fun stop() {
        lock.withLock {
            running = false
            paused = false
            work = null
            resizeLocked(0)
            retireSidecarLocked()
            statsThread?.interrupt()
            statsThread = null
            changed.signalAll()
        }
    }

    private fun setJobLocked(job: MiningJob) {
        if (work?.job !== job) {
            work = Work(job)
        }
    }

    private fun resizeLocked(count: Int) {
        while (workers.size > count) {
            val worker = workers.removeAt(workers.size - 1)
            worker.retired = true
            worker.thread?.interrupt()
        }
        while (workers.size < count) {
            val worker = Worker(workers.size, miner, sidecar = false)
            workers += worker
            launch(worker, "miner-worker-${worker.index}")
        }
    }

    private fun startSidecarLocked() {
        val extra = sidecarMiner ?: return
        if (sidecarWorker == null) {
            val worker = Worker(SIDECAR_INDEX, extra, sidecar = true)
            sidecarWorker = worker
            launch(worker, "gpu-worker")
        }
    }

    private fun retireSidecarLocked() {
        sidecarWorker?.let {
            it.retired = true
            it.thread?.interrupt()
        }
        sidecarWorker = null
    }

    private fun launch(worker: Worker, name: String) {
        worker.thread = thread(isDaemon = true, name = name) { workerLoop(worker) }
    }

    private fun workerLoop(worker: Worker) {
        val batch = if (worker.sidecar) sidecarBatchIterations else batchIterations
        try {
            workerThreadCustomizer()
            while (!worker.retired) {
                if (worker.sidecar && !sidecarGate()) {
                    Thread.sleep(IDLE_WAIT_MILLIS)
                    continue
                }
                val current = awaitWork(worker) ?: break
                val start = current.cursor.getAndAdd(batch.toLong())
                if (start >= nonceSpace) {
                    renew(current)
                    continue
                }
                mineChunk(
                    worker,
                    current,
                    start,
                    minOf(start + batch, nonceSpace)
                )
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (error: Throwable) {
            if (!worker.retired) {
                lock.withLock { workers.remove(worker) }
                listener.onWorkerFailure(worker.index, error)
            }
        }
    }

    private fun awaitWork(worker: Worker): Work? {
        lock.withLock {
            while (!worker.retired && (paused || work == null)) {
                changed.await()
            }
            return if (worker.retired) null else work
        }
    }

    private fun mineChunk(worker: Worker, current: Work, start: Long, end: Long) {
        var next = start
        while (next < end && !worker.retired && !paused && work === current) {
            val result = worker.miner.mine(
                header = current.job.header,
                startNonce = next.toInt(),
                step = 1,
                iterations = (end - next).toInt(),
                target = current.job.targetBytes
            )
            check(result.hashes > 0) { "miner returned no hashes" }
            totalHashes.addAndGet(result.hashes)
            worker.hashes.addAndGet(result.hashes)
            if (result.backendKind == MineBackendKind.GPU) {
                gpuHashes.addAndGet(result.hashes)
            }
            next += result.hashes

            result.nonce?.let { nonce ->
                val hash = worker.miner.hashHeader(current.job.header, nonce.toInt())
                listener.onCandidate(current.job, nonce, hash)
            }
        }
    }

    private fun renew(exhausted: Work) {
        val next = listener.onExhausted(exhausted.job)
        lock.withLock {
            if (work === exhausted) {
                if (next != null) {
                    work = Work(next)
                    changed.signalAll()
                } else {
                    changed.await(IDLE_WAIT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)
                }
            }
        }
    }

    private fun statsLoop() {
        val self = Thread.currentThread()
        var previousHashes = totalHashes.get()
        var previousWorkers = emptyMap<Worker, Long>()
        var previousGpu = gpuHashes.get()
        var previousNanos = System.nanoTime()

        while (running && !self.isInterrupted) {
            try {
                Thread.sleep(statsIntervalMillis)
            } catch (_: InterruptedException) {
                return
            }

            val now = System.nanoTime()
            val total = totalHashes.get()
            val seconds = ((now - previousNanos) / 1_000_000_000.0)
                .coerceAtLeast(1e-9)
            val gpuTotal = gpuHashes.get()
            val gpuRate = ((gpuTotal - previousGpu) / seconds).coerceAtLeast(0.0)
            val rate = ((total - previousHashes) / seconds).coerceAtLeast(0.0)
            val snapshot = lock.withLock { workers.toList() }
            val counts = snapshot.associateWith { it.hashes.get() }
            val rates = snapshot.map { worker ->
                (counts.getValue(worker) - (previousWorkers[worker] ?: 0L)) / seconds
            }

            if (!running) {
                return
            }
            listener.onStats(
                Stats(
                    totalHashes = total,
                    hashesPerSecond = rate,
                    activeWorkers = if (paused) 0 else snapshot.size,
                    workerHashesPerSecond = rates,
                    cpuHashesPerSecond = (rate - gpuRate).coerceAtLeast(0.0),
                    gpuHashesPerSecond = gpuRate
                )
            )

            previousHashes = total
            previousWorkers = counts
            previousGpu = gpuTotal
            previousNanos = now
        }
    }

    private companion object {
        const val NONCE_SPACE = 0x1_0000_0000L
        const val IDLE_WAIT_MILLIS = 100L
        const val SIDECAR_INDEX = -1
    }
}

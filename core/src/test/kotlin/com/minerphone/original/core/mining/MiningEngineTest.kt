package com.minerphone.original.core.mining

import com.minerphone.original.core.stratum.StratumJob
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MiningEngineTest {
    private val job = MiningJob.from(
        job = StratumJob(
            jobId = "job-1",
            previousHash = "00".repeat(32),
            coinbase1 = "0102",
            coinbase2 = "0304",
            merkleBranches = emptyList(),
            version = "20000000",
            networkBits = "1d00ffff",
            networkTime = "5f5e1000",
            cleanJobs = true
        ),
        extranonce1 = "aabb",
        extranonce2 = "00000001",
        target = Target.fromDifficulty(1.0)
    )

    @Test
    fun reportsStatsAndStops() {
        val stats = CountDownLatch(1)
        val engine = MiningEngine(
            miner = FakeMiner(),
            listener = listener(
                onStats = { stats.countDown() }
            ),
            batchIterations = 100,
            statsIntervalMillis = 20
        )

        engine.start(job, workerCount = 2)
        assertTrue(stats.await(2, TimeUnit.SECONDS))
        assertTrue(engine.totalHashesSnapshot > 0)

        engine.stop()
        assertEquals(MiningEngine.State.STOPPED, engine.state)
    }

    @Test
    fun reportsPerWorkerHashrates() {
        val stats = CountDownLatch(1)
        val rates = AtomicReference<List<Double>>()
        val engine = MiningEngine(
            miner = FakeMiner(),
            listener = listener(
                onStats = { current ->
                    if (current.workerHashesPerSecond.size == 2 &&
                        current.workerHashesPerSecond.sum() > 0.0
                    ) {
                        rates.set(current.workerHashesPerSecond)
                        stats.countDown()
                    }
                }
            ),
            batchIterations = 100,
            statsIntervalMillis = 20
        )

        engine.start(job, workerCount = 2)
        assertTrue(stats.await(2, TimeUnit.SECONDS))
        assertEquals(2, rates.get()!!.size)
        assertTrue(rates.get()!!.all { it >= 0.0 })

        engine.stop()
    }

    @Test
    fun reportsSplitCpuGpuHashrates() {
        val stats = CountDownLatch(1)
        val split = AtomicReference<Triple<Double, Double, Double>>()
        val engine = MiningEngine(
            miner = FakeMiner(hashesPerCall = 100, gpuOnOddCalls = true),
            listener = listener(
                onStats = { current ->
                    if (current.cpuHashesPerSecond > 0.0 &&
                        current.gpuHashesPerSecond > 0.0
                    ) {
                        split.set(
                            Triple(
                                current.cpuHashesPerSecond,
                                current.gpuHashesPerSecond,
                                current.hashesPerSecond
                            )
                        )
                        stats.countDown()
                    }
                }
            ),
            batchIterations = 100,
            statsIntervalMillis = 20
        )

        engine.start(job, workerCount = 1)
        assertTrue(stats.await(2, TimeUnit.SECONDS))
        val (cpuRate, gpuRate, totalRate) = split.get()!!
        assertTrue(cpuRate > 0.0)
        assertTrue(gpuRate > 0.0)
        assertEquals(totalRate, cpuRate + gpuRate, 0.01)
        assertTrue(engine.gpuHashesSnapshot > 0)

        engine.stop()
    }

    @Test
    fun cpuOnlyReportsZeroGpuHashrate() {
        val stats = CountDownLatch(1)
        val gpuRate = AtomicReference<Double>()
        val engine = MiningEngine(
            miner = FakeMiner(hashesPerCall = 100),
            listener = listener(
                onStats = { current ->
                    if (current.hashesPerSecond > 0.0) {
                        gpuRate.set(current.gpuHashesPerSecond)
                        stats.countDown()
                    }
                }
            ),
            batchIterations = 100,
            statsIntervalMillis = 20
        )

        engine.start(job, workerCount = 1)
        assertTrue(stats.await(2, TimeUnit.SECONDS))
        assertEquals(0.0, gpuRate.get()!!, 0.0)
        assertEquals(0L, engine.gpuHashesSnapshot)

        engine.stop()
    }

    @Test
    fun sidecarCountsGpuHashesSeparatelyFromCpu() {
        val engine = MiningEngine(
            miner = FakeMiner(hashesPerCall = 100),
            sidecarMiner = FakeMiner(hashesPerCall = 100, alwaysGpu = true),
            listener = listener(),
            batchIterations = 100,
            statsIntervalMillis = 20
        )

        engine.start(job, workerCount = 2)
        val deadline = System.currentTimeMillis() + 2_000
        while (System.currentTimeMillis() < deadline) {
            if (engine.gpuHashesSnapshot > 0 &&
                engine.totalHashesSnapshot > engine.gpuHashesSnapshot
            ) {
                break
            }
            Thread.sleep(20)
        }

        assertTrue(engine.gpuHashesSnapshot > 0)
        assertTrue(engine.totalHashesSnapshot > engine.gpuHashesSnapshot)

        engine.stop()
        assertEquals(0, engine.activeWorkersSnapshot)
    }

    @Test
    fun sidecarUsesItsOwnDisjointNoncePartition() {
        val cpuRecorder = RecordingMiner(MineBackendKind.CPU)
        val gpuRecorder = RecordingMiner(MineBackendKind.GPU)
        val engine = MiningEngine(
            miner = cpuRecorder,
            sidecarMiner = gpuRecorder,
            listener = listener(),
            batchIterations = 10,
            statsIntervalMillis = 20
        )

        engine.start(job, workerCount = 2)
        Thread.sleep(300)
        engine.stop()

        val cpuCalls = synchronized(cpuRecorder.calls) {
            cpuRecorder.calls.toList()
        }
        val gpuCalls = synchronized(gpuRecorder.calls) {
            gpuRecorder.calls.toList()
        }
        assertTrue(cpuCalls.isNotEmpty())
        assertTrue(gpuCalls.isNotEmpty())
        val starts = (cpuCalls + gpuCalls).map { it.first }
        assertEquals(starts.size, starts.toSet().size)
    }

    @Test
    fun sidecarPausesWithTheEngine() {
        val engine = MiningEngine(
            miner = FakeMiner(hashesPerCall = 100),
            sidecarMiner = FakeMiner(hashesPerCall = 100, alwaysGpu = true),
            listener = listener(),
            batchIterations = 100,
            statsIntervalMillis = 20
        )

        engine.start(job, workerCount = 1)
        val deadline = System.currentTimeMillis() + 2_000
        while (System.currentTimeMillis() < deadline &&
            engine.gpuHashesSnapshot == 0L
        ) {
            Thread.sleep(20)
        }
        assertTrue(engine.gpuHashesSnapshot > 0)

        engine.pause()
        Thread.sleep(60)
        val atPause = engine.gpuHashesSnapshot
        Thread.sleep(200)
        assertEquals(atPause, engine.gpuHashesSnapshot)

        engine.resume()
        engine.stop()
    }

    @Test
    fun closedSidecarGateIdlesSidecarWhileCpuKeepsMining() {
        val gateOpen = AtomicBoolean(false)
        val engine = MiningEngine(
            miner = FakeMiner(hashesPerCall = 100),
            sidecarMiner = FakeMiner(hashesPerCall = 100, alwaysGpu = true),
            sidecarGate = { gateOpen.get() },
            listener = listener(),
            batchIterations = 100,
            statsIntervalMillis = 20
        )

        engine.start(job, workerCount = 1)
        Thread.sleep(250)
        assertEquals(0L, engine.gpuHashesSnapshot)
        assertTrue(engine.totalHashesSnapshot > 0)

        gateOpen.set(true)
        val deadline = System.currentTimeMillis() + 2_000
        while (System.currentTimeMillis() < deadline &&
            engine.gpuHashesSnapshot == 0L
        ) {
            Thread.sleep(20)
        }
        assertTrue(engine.gpuHashesSnapshot > 0)

        engine.stop()
    }

    @Test
    fun reportsCandidate() {
        val candidate = AtomicReference<Long>()
        val found = CountDownLatch(1)
        val engine = MiningEngine(
            miner = FakeMiner(candidateCall = 0, hashesPerCall = 10),
            listener = listener(
                onCandidate = { _, nonce, _ ->
                    candidate.set(nonce)
                    found.countDown()
                }
            ),
            batchIterations = 100,
            statsIntervalMillis = 20
        )

        engine.start(job, workerCount = 1)
        assertTrue(found.await(2, TimeUnit.SECONDS))
        assertEquals(0x1234L, candidate.get()!!)

        engine.stop()
    }

    @Test
    fun pausesAndResumes() {
        val engine = MiningEngine(
            miner = FakeMiner(),
            listener = listener(),
            batchIterations = 100,
            statsIntervalMillis = 20
        )

        engine.start(job, workerCount = 1)
        engine.pause()
        assertEquals(MiningEngine.State.PAUSED, engine.state)
        engine.resume()
        assertEquals(MiningEngine.State.RUNNING, engine.state)
        engine.stop()
    }

    @Test
    fun reportsWorkerFailure() {
        val failure = CountDownLatch(1)
        val engine = MiningEngine(
            miner = FailingMiner(),
            listener = listener(
                onWorkerFailure = { _, _ -> failure.countDown() }
            ),
            batchIterations = 100,
            statsIntervalMillis = 20
        )

        engine.start(job, workerCount = 1)
        assertTrue(failure.await(2, TimeUnit.SECONDS))
        engine.stop()
    }

    @Test
    fun resizingAndRestartingNeverRepeatsANonce() {
        val miner = StartsMiner()
        val engine = MiningEngine(
            miner = miner,
            listener = listener(),
            batchIterations = 100,
            statsIntervalMillis = 20
        )

        engine.start(job, workerCount = 3)
        Thread.sleep(50)
        engine.setWorkerCount(1)
        engine.restartWorkers()
        engine.setWorkerCount(4)
        Thread.sleep(50)
        engine.pause()
        engine.start(job, workerCount = 2, resetHashes = false)
        Thread.sleep(50)
        engine.stop()

        val starts = miner.starts.toList()
        assertTrue(starts.size > 3)
        assertEquals(starts.size, starts.toSet().size)
    }

    @Test
    fun asksForNewWorkWhenNoncesRunOut() {
        val renewed = CountDownLatch(3)
        val engine = MiningEngine(
            miner = FakeMiner(),
            listener = object : MiningEngine.Listener {
                override fun onStats(stats: MiningEngine.Stats) = Unit
                override fun onCandidate(job: MiningJob, nonce: Long, hash: ByteArray) = Unit
                override fun onWorkerFailure(workerIndex: Int, error: Throwable) = Unit
                override fun onExhausted(job: MiningJob): MiningJob {
                    renewed.countDown()
                    return MiningJob.from(job.source, job.extranonce1, job.extranonce2, job.target)
                }
            },
            batchIterations = 100,
            statsIntervalMillis = 20,
            nonceSpace = 300
        )

        engine.start(job, workerCount = 2)
        assertTrue(renewed.await(2, TimeUnit.SECONDS))
        engine.stop()
    }

    private class StartsMiner : Miner {
        val starts = java.util.concurrent.ConcurrentLinkedQueue<Int>()

        override fun mine(
            header: ByteArray,
            startNonce: Int,
            step: Int,
            iterations: Int,
            target: ByteArray
        ): MineBatchResult {
            starts.add(startNonce)
            Thread.sleep(1)
            return MineBatchResult(nonce = null, hashes = iterations.toLong())
        }

        override fun hashHeader(header: ByteArray, nonce: Int): ByteArray = ByteArray(32)

        override fun backendName(): String = "recording"
    }

    private fun listener(
        onStats: (MiningEngine.Stats) -> Unit = {},
        onCandidate: (MiningJob, Long, ByteArray) -> Unit = { _, _, _ -> },
        onWorkerFailure: (Int, Throwable) -> Unit = { _, _ -> }
    ) = object : MiningEngine.Listener {
        override fun onStats(stats: MiningEngine.Stats) = onStats(stats)

        override fun onCandidate(job: MiningJob, nonce: Long, hash: ByteArray) =
            onCandidate(job, nonce, hash)

        override fun onWorkerFailure(workerIndex: Int, error: Throwable) =
            onWorkerFailure(workerIndex, error)
    }

    private class FakeMiner(
        private val candidateCall: Int = -1,
        private val hashesPerCall: Long = 100,
        private val gpuOnOddCalls: Boolean = false,
        private val alwaysGpu: Boolean = false
    ) : Miner {
        private val calls = AtomicInteger(0)

        override fun mine(
            header: ByteArray,
            startNonce: Int,
            step: Int,
            iterations: Int,
            target: ByteArray
        ): MineBatchResult {
            val call = calls.getAndIncrement()
            return MineBatchResult(
                nonce = if (call == candidateCall) 0x1234L else null,
                hashes = hashesPerCall,
                backendKind = if (alwaysGpu ||
                    (gpuOnOddCalls && call % 2 == 1)
                ) {
                    MineBackendKind.GPU
                } else {
                    MineBackendKind.CPU
                }
            )
        }

        override fun hashHeader(header: ByteArray, nonce: Int): ByteArray =
            ByteArray(32) { 0x11 }

        override fun backendName(): String = "fake"
    }

    private class RecordingMiner(
        private val kind: MineBackendKind
    ) : Miner {
        val calls = mutableListOf<Pair<Int, Int>>()

        override fun mine(
            header: ByteArray,
            startNonce: Int,
            step: Int,
            iterations: Int,
            target: ByteArray
        ): MineBatchResult {
            synchronized(calls) { calls.add(startNonce to step) }
            return MineBatchResult(
                nonce = null,
                hashes = iterations.toLong(),
                backendKind = kind
            )
        }

        override fun hashHeader(header: ByteArray, nonce: Int): ByteArray =
            ByteArray(32) { 0x11 }

        override fun backendName(): String =
            if (kind == MineBackendKind.GPU) "fake-gpu" else "fake-cpu"
    }

    private class FailingMiner : Miner {
        override fun mine(
            header: ByteArray,
            startNonce: Int,
            step: Int,
            iterations: Int,
            target: ByteArray
        ): MineBatchResult = error("boom")

        override fun hashHeader(header: ByteArray, nonce: Int): ByteArray =
            ByteArray(32)

        override fun backendName(): String = "failing"
    }
}

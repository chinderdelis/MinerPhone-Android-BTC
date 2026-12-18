package com.minerphone.original.mining

import android.util.Log
import com.minerphone.original.core.mining.BackendSelfTest
import com.minerphone.original.core.mining.KotlinMiner
import com.minerphone.original.core.mining.Miner
import com.minerphone.original.nativebridge.Native

/**
 * Picks the mining backend: the native engine when it loads and passes its
 * self-test, otherwise the pure-Kotlin fallback so mining still works on
 * devices without a usable native library. On ARMv8 devices the two-lane
 * and three-lane native paths are micro-benchmarked once at startup and
 * the faster one wins (the triple lane must be clearly ahead to be chosen).
 * When GPU mining is requested, [createGpuSidecar] returns a verified
 * GPU miner that the engine runs on its own dedicated thread with its
 * own nonce partition, on top of the selected CPU miner.
 */
object MinerFactory {
    const val ENGINE_AUTO = "auto"
    const val ENGINE_TWO_WAY = "2way"
    const val ENGINE_THREE_WAY = "3way"

    /**
     * [engine] is [ENGINE_AUTO], [ENGINE_TWO_WAY] or [ENGINE_THREE_WAY].
     * A forced 3-way still needs its verification to pass; otherwise 2-way.
     */
    fun create(engine: String = ENGINE_AUTO): Miner = try {
        val native = NativeMiner()
        val selfTest = BackendSelfTest(native).run()
        Log.i(TAG, "native self-test passed=${selfTest.passed} (${selfTest.detail})")
        if (!selfTest.passed) {
            KotlinMiner()
        } else {
            selectCpuMiner(native, engine)
        }
    } catch (error: Throwable) {
        Log.w(TAG, "native backend unavailable, using Kotlin fallback", error)
        KotlinMiner()
    }

    private fun selectCpuMiner(native: NativeMiner, engine: String): Miner {
        val useTriple = when (engine) {
            ENGINE_THREE_WAY -> tripleUsable()
            ENGINE_TWO_WAY -> false
            else -> tripleIsFaster()
        }
        return if (useTriple) {
            Log.i(TAG, "selected armv8-sha2-3way (engine=$engine)")
            NativeMiner(preferTriple = true)
        } else {
            Log.i(TAG, "selected armv8-sha2-2way (engine=$engine)")
            native
        }
    }

    /**
     * Returns a miner for the engine's dedicated sidecar thread when the
     * GPU verifies and benchmarks above zero; null (CPU only) otherwise.
     * The sidecar mines its own nonce partition in parallel and never
     * takes a CPU worker's slot.
     */
    fun createGpuSidecar(): Miner? {
        val gpuMiner = GpuMiner()
        val gpuRate = if (gpuVerified()) gpuHashesPerSecond() else 0.0
        if (gpuRate <= 0.0) {
            Log.i(TAG, "gpu sidecar unavailable/unverified, CPU only")
            return null
        }
        Log.i(TAG, "gpu sidecar gpuRate=${gpuRate.toLong()}")
        return gpuMiner
    }

    private fun gpuVerified(): Boolean {
        return try {
        if (!Native.gpuAvailable()) {
            Log.i(TAG, "gpu unavailable (no usable GPU backend on this device)")
            return false
        }
        val header = ByteArray(80)
        var allOk = true
        for (lane in 0..2) {
            val expected = Native.sha256dHeader(header, lane)
            val actual = Native.sha256dHeaderGpu(header, lane)
            val matches = actual != null && actual.contentEquals(expected)
            Log.i(TAG, "gpu digest lane $lane matches=$matches")
            allOk = allOk && matches
        }
        if (!allOk) {
            return false
        }
        for (expectedNonce in 0..2) {
            val digest = Native.sha256dHeader(header, expectedNonce)
            val target = ByteArray(32)
            for (index in 0 until 32) {
                target[index] = digest[31 - index]
            }
            val result = Native.mineGpu(
                header = header,
                startNonce = expectedNonce,
                step = 1,
                iterations = 3,
                target = target
            )
            val laneOk = result[0] == expectedNonce.toLong() && result[1] == 3L
            Log.i(
                TAG,
                "gpu lane $expectedNonce ok=$laneOk " +
                    "resultNonce=${result[0]} hashes=${result[1]}"
            )
            allOk = allOk && laneOk
        }
        Log.i(TAG, "gpu verification passed=$allOk")
        allOk
    } catch (error: Throwable) {
        Log.w(TAG, "gpu verification failed, CPU only", error)
        false
    }
    }

    private fun gpuHashesPerSecond(): Double {
        val header = ByteArray(80)
        val neverMatches = ByteArray(32)
        var best = Long.MAX_VALUE
        repeat(2) {
            val started = System.nanoTime()
            val result = Native.mineGpu(
                header, 0, 1, BENCH_ITERATIONS, neverMatches
            )
            if (result[1] == BENCH_ITERATIONS.toLong()) {
                best = minOf(best, System.nanoTime() - started)
            }
        }
        return if (best == Long.MAX_VALUE) {
            0.0
        } else {
            BENCH_ITERATIONS * 1_000_000_000.0 / best
        }
    }

    private fun tripleUsable(): Boolean {
        if (!Native.sha256Armv8Available()) {
            Log.i(TAG, "ARMv8 SHA2 unavailable, triple skipped")
            return false
        }
        val verified = tripleVerified()
        Log.i(TAG, "triple verification passed=$verified")
        return verified
    }

    /**
     * Interleaved rounds with the median per variant: both variants see the
     * same thermal and scheduler drift, and a single short run cannot flip
     * the choice. 3-way must be at least 5% faster to be chosen.
     */
    private fun tripleIsFaster(): Boolean {
        if (!tripleUsable()) {
            return false
        }
        val header = ByteArray(80)
        val neverMatches = ByteArray(32)

        fun timeNanos(triple: Boolean): Long {
            val started = System.nanoTime()
            if (triple) {
                Native.mineTriple(header, 0, 1, BENCH_ITERATIONS, neverMatches)
            } else {
                Native.mine(header, 0, 1, BENCH_ITERATIONS, neverMatches)
            }
            return System.nanoTime() - started
        }

        val pairTimes = ArrayList<Long>()
        val tripleTimes = ArrayList<Long>()
        repeat(BENCH_ROUNDS) { round ->
            if (round % 2 == 0) {
                pairTimes += timeNanos(triple = false)
                tripleTimes += timeNanos(triple = true)
            } else {
                tripleTimes += timeNanos(triple = true)
                pairTimes += timeNanos(triple = false)
            }
        }
        val pairNanos = pairTimes.median()
        val tripleNanos = tripleTimes.median()
        val faster = tripleNanos * 100L < pairNanos * 95L
        Log.i(
            TAG,
            "bench rounds=$BENCH_ROUNDS pairNs=$pairNanos " +
                "tripleNs=$tripleNanos tripleFaster=$faster"
        )
        return faster
    }

    private fun List<Long>.median(): Long {
        val sorted = sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2
        } else {
            sorted[middle]
        }
    }

    /**
     * The triple path must reproduce a known digest on its third lane
     * before it is ever trusted for real shares.
     */
    private fun tripleVerified(): Boolean {
        val header = ByteArray(80)

        val tripleDigests = Native.sha256dHeaderTriple(header, 0, 1, 2)
        for (lane in 0..2) {
            val expected = Native.sha256dHeader(header, lane)
            val matches = tripleDigests[lane].contentEquals(expected)
            Log.i(
                TAG,
                "triple digest lane $lane matches=$matches " +
                    "triple=${tripleDigests[lane].toHexPrefix()} " +
                    "expected=${expected.toHexPrefix()}"
            )
        }

        var allLanesOk = true

        // Each lane is checked as the first nonce of its own call so a
        // failure names the broken lane instead of just the batch.
        for (expectedNonce in 0..2) {
            val digest = Native.sha256dHeader(header, expectedNonce)

            // Target equal to the digest value: only hashes at or below
            // it pass, and this lane produces exactly this digest.
            val target = ByteArray(32)
            for (index in 0 until 32) {
                target[index] = digest[31 - index]
            }

            val result = Native.mineTriple(
                header = header,
                startNonce = expectedNonce,
                step = 1,
                iterations = 3,
                target = target
            )
            // Hashes are counted up to the winning nonce.
            val laneOk = result[0] == expectedNonce.toLong() &&
                result[1] == 1L
            Log.i(
                TAG,
                "triple lane $expectedNonce ok=$laneOk " +
                    "resultNonce=${result[0]} hashes=${result[1]}"
            )
            allLanesOk = allLanesOk && laneOk
        }

        return allLanesOk
    }

    private fun ByteArray.toHexPrefix(): String =
        take(8).joinToString("") { "%02x".format(it) }

    private const val TAG = "MinerFactory"
    private const val BENCH_ITERATIONS = 1_000_000
    private const val BENCH_ROUNDS = 4
}

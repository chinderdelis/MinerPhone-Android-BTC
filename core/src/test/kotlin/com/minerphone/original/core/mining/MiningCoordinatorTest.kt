package com.minerphone.original.core.mining

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiningCoordinatorTest {
    @Test
    fun connectsMinesAndSubmitsShare() {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        server.soTimeout = 5_000
        val submitLine = LinkedBlockingQueue<String>()

        val serverThread = thread(isDaemon = true) {
            server.accept().use { connection ->
                val reader = BufferedReader(
                    InputStreamReader(
                        connection.getInputStream(),
                        StandardCharsets.UTF_8
                    )
                )
                val writer = BufferedWriter(
                    OutputStreamWriter(
                        connection.getOutputStream(),
                        StandardCharsets.UTF_8
                    )
                )

                fun send(line: String) {
                    writer.write(line)
                    writer.newLine()
                    writer.flush()
                }

                reader.readLine()
                send(
                    """{"id":1,"result":[[["mining.set_difficulty","sub-1"]],"aabb",4],"error":null}"""
                )

                reader.readLine()
                send("""{"id":2,"result":true,"error":null}""")
                send(
                    """{"id":null,"method":"mining.set_difficulty","params":[0.001]}"""
                )
                send(
                    """{"id":null,"method":"mining.notify","params":["job-1","${"00".repeat(32)}","0102","0304",[],"20000000","1d00ffff","5f5e1000",true]}"""
                )

                val submit = reader.readLine()
                if (submit != null) {
                    submitLine.add(submit)
                    val id = Json.parseToJsonElement(submit)
                        .jsonObject["id"]!!.jsonPrimitive.content
                    send("""{"id":$id,"result":true,"error":null}""")
                }
                Thread.sleep(200)
            }
        }

        val mining = CountDownLatch(1)
        val share = CountDownLatch(1)
        val accepted = CountDownLatch(1)
        val coordinator = MiningCoordinator(
            miner = FakeMiner(),
            listener = listener(
                onStatus = { status ->
                    if (status.connection == MiningCoordinator.ConnectionState.MINING) {
                        mining.countDown()
                    }
                    if (status.sharesAccepted > 0) {
                        accepted.countDown()
                    }
                },
                onShareSubmitted = { _, _, _ -> share.countDown() }
            ),
            workerCount = 1,
            batchIterations = 100,
            statsIntervalMillis = 20
        )

        coordinator.start(
            MiningCoordinator.Config(
                host = InetAddress.getLoopbackAddress().hostAddress,
                port = server.localPort,
                username = "worker",
                password = "x"
            )
        )

        assertTrue(mining.await(5, TimeUnit.SECONDS))
        assertTrue(share.await(5, TimeUnit.SECONDS))
        assertTrue(accepted.await(5, TimeUnit.SECONDS))
        assertEquals(
            coordinator.statusSnapshot.toString(),
            1L,
            coordinator.statusSnapshot.sharesSubmitted
        )
        assertEquals(1L, coordinator.statusSnapshot.sharesAccepted)
        assertEquals(0L, coordinator.statusSnapshot.sharesRejected)
        assertEquals(1L, coordinator.statusSnapshot.blockCandidates)
        assertEquals(0x1234L, coordinator.statusSnapshot.lastBlockCandidateNonce)

        val submit = submitLine.poll(5, TimeUnit.SECONDS)
        assertNotNull(submit)
        val request = Json.parseToJsonElement(submit!!).jsonObject
        assertEquals("mining.submit", request["method"]!!.jsonPrimitive.content)
        val params = request["params"]!!.jsonArray
        assertEquals("worker", params[0].jsonPrimitive.content)
        assertEquals("job-1", params[1].jsonPrimitive.content)
        assertEquals("00000000", params[2].jsonPrimitive.content)
        assertEquals("5f5e1000", params[3].jsonPrimitive.content)
        assertEquals("00001234", params[4].jsonPrimitive.content)

        coordinator.stop()
        server.close()
        serverThread.join(2_000)
    }

    @Test
    fun pauseResumeKeepsShareCounters() {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        server.soTimeout = 5_000
        val submitLines = LinkedBlockingQueue<String>()

        val serverThread = thread(isDaemon = true) {
            server.accept().use { connection ->
                val reader = BufferedReader(
                    InputStreamReader(
                        connection.getInputStream(),
                        StandardCharsets.UTF_8
                    )
                )
                val writer = BufferedWriter(
                    OutputStreamWriter(
                        connection.getOutputStream(),
                        StandardCharsets.UTF_8
                    )
                )

                fun send(line: String) {
                    writer.write(line)
                    writer.newLine()
                    writer.flush()
                }

                reader.readLine()
                send(
                    """{"id":1,"result":[[["mining.set_difficulty","sub-1"]],"aabb",4],"error":null}"""
                )

                reader.readLine()
                send("""{"id":2,"result":true,"error":null}""")
                send(
                    """{"id":null,"method":"mining.set_difficulty","params":[0.001]}"""
                )
                send(
                    """{"id":null,"method":"mining.notify","params":["job-1","${"00".repeat(32)}","0102","0304",[],"20000000","1d00ffff","5f5e1000",true]}"""
                )

                repeat(2) {
                    val submit = reader.readLine() ?: return@use
                    submitLines.add(submit)
                    val id = Json.parseToJsonElement(submit)
                        .jsonObject["id"]!!.jsonPrimitive.content
                    send("""{"id":$id,"result":true,"error":null}""")
                }
                Thread.sleep(200)
            }
        }

        val miner = FakeMiner()
        miner.arm()
        val firstAccepted = CountDownLatch(1)
        val secondAccepted = CountDownLatch(1)
        val coordinator = MiningCoordinator(
            miner = miner,
            listener = listener(
                onStatus = { status ->
                    if (status.sharesAccepted >= 1) {
                        firstAccepted.countDown()
                    }
                    if (status.sharesAccepted >= 2) {
                        secondAccepted.countDown()
                    }
                }
            ),
            workerCount = 1,
            batchIterations = 100,
            statsIntervalMillis = 20
        )

        coordinator.start(
            MiningCoordinator.Config(
                host = InetAddress.getLoopbackAddress().hostAddress,
                port = server.localPort,
                username = "worker",
                password = "x"
            )
        )

        assertTrue(firstAccepted.await(5, TimeUnit.SECONDS))
        coordinator.pause("thermal", untilMillis = 42_000L)
        miner.arm()
        coordinator.resume("thermal")
        assertTrue(secondAccepted.await(5, TimeUnit.SECONDS))

        assertEquals(2L, coordinator.statusSnapshot.sharesSubmitted)
        assertEquals(2L, coordinator.statusSnapshot.sharesAccepted)
        assertEquals(0L, coordinator.statusSnapshot.sharesRejected)
        assertEquals(2, submitLines.size)

        coordinator.stop()
        server.close()
        serverThread.join(2_000)
    }

    @Test
    fun pauseReasonsAreReferenceCounted() {
        val coordinator = MiningCoordinator(
            miner = FakeMiner(),
            listener = listener(),
            workerCount = 4,
            batchIterations = 100,
            statsIntervalMillis = 20
        )

        coordinator.pause("thermal", untilMillis = 42_000L)
        assertTrue(coordinator.statusSnapshot.paused)
        assertEquals("thermal", coordinator.statusSnapshot.pauseReason)
        assertEquals(42_000L, coordinator.statusSnapshot.pauseUntilMillis)

        coordinator.pause("power")
        coordinator.resume("thermal")
        assertTrue(coordinator.statusSnapshot.paused)
        assertTrue(coordinator.statusSnapshot.lastMessage!!.contains("power"))

        coordinator.resume("power")
        assertFalse(coordinator.statusSnapshot.paused)
        assertNull(coordinator.statusSnapshot.pauseReason)
        assertNull(coordinator.statusSnapshot.pauseUntilMillis)
    }

    private fun listener(
        onStatus: (MiningCoordinator.Status) -> Unit = {},
        onShareSubmitted: (Long, MiningJob, Long) -> Unit = { _, _, _ -> }
    ) = object : MiningCoordinator.Listener {
        override fun onStatus(status: MiningCoordinator.Status) = onStatus(status)

        override fun onCandidate(job: MiningJob, nonce: Long, hash: ByteArray) = Unit

        override fun onShareSubmitted(id: Long, job: MiningJob, nonce: Long) =
            onShareSubmitted(id, job, nonce)

        override fun onError(error: Throwable) = Unit
    }

    private class FakeMiner : Miner {
        private val candidateReturned = AtomicBoolean(false)

        fun arm() {
            candidateReturned.set(false)
        }

        override fun mine(
            header: ByteArray,
            startNonce: Int,
            step: Int,
            iterations: Int,
            target: ByteArray
        ): MineBatchResult = MineBatchResult(
            nonce = if (candidateReturned.compareAndSet(false, true)) {
                0x1234L
            } else {
                null
            },
            hashes = 100
        )

        override fun hashHeader(header: ByteArray, nonce: Int): ByteArray =
            ByteArray(32)

        override fun backendName(): String = "fake"
    }
}

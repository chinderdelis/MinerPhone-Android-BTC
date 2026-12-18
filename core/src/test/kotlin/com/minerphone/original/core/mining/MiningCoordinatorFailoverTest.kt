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
import kotlin.concurrent.thread
import org.junit.Assert.assertTrue
import org.junit.Test

class MiningCoordinatorFailoverTest {
    @Test
    fun failsOverToBackupPool() {
        val closedProbe = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val primaryPort = closedProbe.localPort
        closedProbe.close()

        val backup = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        backup.soTimeout = 5_000
        val authorizeLine = LinkedBlockingQueue<String>()

        val serverThread = thread(isDaemon = true) {
            backup.accept().use { connection ->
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
                val authorize = reader.readLine()
                if (authorize != null) {
                    authorizeLine.add(authorize)
                }
                send("""{"id":2,"result":true,"error":null}""")
                send(
                    """{"id":null,"method":"mining.set_difficulty","params":[0.001]}"""
                )
                send(
                    """{"id":null,"method":"mining.notify","params":["job-1","${"00".repeat(32)}","0102","0304",[],"20000000","1d00ffff","5f5e1000",true]}"""
                )
                Thread.sleep(500)
            }
        }

        val mining = CountDownLatch(1)
        val usingBackup = CountDownLatch(1)
        val coordinator = MiningCoordinator(
            miner = IdleMiner(),
            listener = object : MiningCoordinator.Listener {
                override fun onStatus(status: MiningCoordinator.Status) {
                    if (status.connection == MiningCoordinator.ConnectionState.MINING) {
                        mining.countDown()
                    }
                    if (status.usingBackup) {
                        usingBackup.countDown()
                    }
                }

                override fun onCandidate(
                    job: MiningJob,
                    nonce: Long,
                    hash: ByteArray
                ) = Unit

                override fun onShareSubmitted(
                    id: Long,
                    job: MiningJob,
                    nonce: Long
                ) = Unit

                override fun onError(error: Throwable) = Unit
            },
            workerCount = 1,
            batchIterations = 100,
            statsIntervalMillis = 20,
            reconnectDelayMillis = 50
        )

        coordinator.start(
            MiningCoordinator.Config(
                host = InetAddress.getLoopbackAddress().hostAddress,
                port = primaryPort,
                username = "worker",
                password = "x",
                backupHost = InetAddress.getLoopbackAddress().hostAddress,
                backupPort = backup.localPort,
                backupPassword = "backup-secret"
            )
        )

        assertTrue(mining.await(5, TimeUnit.SECONDS))
        assertTrue(usingBackup.await(5, TimeUnit.SECONDS))
        assertTrue(coordinator.statusSnapshot.usingBackup)

        val authorize = authorizeLine.poll(5, TimeUnit.SECONDS)
        assertTrue(
            "backup password was not used: $authorize",
            authorize != null && authorize.contains("\"backup-secret\"")
        )

        coordinator.stop()
        backup.close()
        serverThread.join(2_000)
    }

    private class IdleMiner : Miner {
        override fun mine(
            header: ByteArray,
            startNonce: Int,
            step: Int,
            iterations: Int,
            target: ByteArray
        ): MineBatchResult = MineBatchResult(nonce = null, hashes = 100)

        override fun hashHeader(header: ByteArray, nonce: Int): ByteArray =
            ByteArray(32)

        override fun backendName(): String = "fake"
    }
}

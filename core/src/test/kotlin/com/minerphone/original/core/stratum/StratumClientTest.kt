package com.minerphone.original.core.stratum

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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StratumClientTest {
    @Test
    fun sendsSubscribeAndReceivesJob() {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        server.soTimeout = 5_000
        val receivedLine = LinkedBlockingQueue<String>()
        val notify = """{"id":null,"method":"mining.notify","params":["job-1","00ff","0102","0304",[],"20000000","1d00ffff","5f5e1000",true]}"""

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

                reader.readLine()?.let(receivedLine::add)
                writer.write(notify)
                writer.newLine()
                writer.flush()
                Thread.sleep(200)
            }
        }

        val connected = CountDownLatch(1)
        val disconnected = CountDownLatch(1)
        val events = LinkedBlockingQueue<StratumEvent>()
        lateinit var client: StratumClient
        client = StratumClient(
            host = InetAddress.getLoopbackAddress().hostAddress,
            port = server.localPort,
            listener = object : StratumClient.Listener {
                override fun onConnected() {
                    connected.countDown()
                    client.send(
                        StratumProtocol.subscribe(1, "MinerPhoneOriginal/test")
                    )
                }

                override fun onEvent(event: StratumEvent) {
                    events.add(event)
                }

                override fun onDisconnected(cause: Throwable?) {
                    disconnected.countDown()
                }
            }
        )

        client.connect()

        assertTrue(connected.await(5, TimeUnit.SECONDS))
        val requestLine = receivedLine.poll(5, TimeUnit.SECONDS)
        assertNotNull(requestLine)
        val request = Json.parseToJsonElement(requestLine!!).jsonObject
        assertEquals("1", request["id"]!!.jsonPrimitive.content)
        assertEquals(
            "mining.subscribe",
            request["method"]!!.jsonPrimitive.content
        )

        val event = events.poll(5, TimeUnit.SECONDS)
        assertTrue(event is StratumEvent.Job)
        assertEquals(
            "job-1",
            (event as StratumEvent.Job).job.jobId
        )

        client.close()
        assertTrue(disconnected.await(5, TimeUnit.SECONDS))
        server.close()
        serverThread.join(2_000)
    }

    @Test(expected = IllegalStateException::class)
    fun sendBeforeConnectFails() {
        val client = StratumClient(
            host = "127.0.0.1",
            port = 1,
            listener = object : StratumClient.Listener {
                override fun onConnected() = Unit
                override fun onEvent(event: StratumEvent) = Unit
                override fun onDisconnected(cause: Throwable?) = Unit
            }
        )
        client.send("{}")
    }
}

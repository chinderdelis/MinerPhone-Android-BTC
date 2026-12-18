package com.minerphone.original.core.stratum

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class StratumClient(
    private val host: String,
    private val port: Int,
    private val listener: Listener,
    private val connectTimeoutMillis: Int = 10_000
) {
    interface Listener {
        fun onConnected()
        fun onEvent(event: StratumEvent)
        fun onDisconnected(cause: Throwable?)
    }

    private val closed = AtomicBoolean(false)
    private val writeLock = Any()

    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var writer: BufferedWriter? = null

    fun connect() {
        check(!closed.get()) { "client is closed" }

        thread(
            start = true,
            isDaemon = true,
            name = "stratum-$host:$port"
        ) {
            runConnection()
        }
    }

    fun send(line: String) {
        synchronized(writeLock) {
            val output = writer ?: error("not connected")
            output.write(line)
            output.newLine()
            output.flush()
        }
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            socket?.close()
        }
    }

    private fun runConnection() {
        var failure: Throwable? = null

        try {
            val connection = Socket()
            connection.connect(
                InetSocketAddress(host, port),
                connectTimeoutMillis
            )
            socket = connection
            if (closed.get()) {
                return
            }

            val output = BufferedWriter(
                OutputStreamWriter(
                    connection.getOutputStream(),
                    StandardCharsets.UTF_8
                )
            )
            writer = output

            listener.onConnected()

            val input = BufferedReader(
                InputStreamReader(
                    connection.getInputStream(),
                    StandardCharsets.UTF_8
                )
            )

            while (!closed.get()) {
                val line = input.readLine() ?: break
                listener.onEvent(StratumProtocol.parse(line))
            }
        } catch (error: Throwable) {
            failure = error
        } finally {
            writer = null
            connectedSocket()?.close()
            socket = null
            listener.onDisconnected(if (closed.get()) null else failure)
        }
    }

    private fun connectedSocket(): Socket? = socket
}

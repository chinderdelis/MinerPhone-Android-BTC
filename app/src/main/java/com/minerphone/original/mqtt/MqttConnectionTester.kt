package com.minerphone.original.mqtt

import com.minerphone.original.core.mqtt.MqttConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence

object MqttConnectionTester {
    suspend fun test(config: MqttConfig): Result<Unit> = withContext(Dispatchers.IO) {
        val validation = config.copy(enabled = true).validate()
        if (validation != null) {
            return@withContext Result.failure(IllegalArgumentException(validation))
        }

        var client: MqttAsyncClient? = null
        try {
            val nextClient = MqttAsyncClient(
                config.brokerUri(),
                config.cleanClientId().take(55) + "-test",
                MemoryPersistence()
            )
            client = nextClient
            val options = MqttConnectOptions().apply {
                isAutomaticReconnect = false
                isCleanSession = true
                connectionTimeout = 10
                keepAliveInterval = 30
                if (config.username.isNotBlank()) {
                    userName = config.username
                }
                if (config.password.isNotEmpty()) {
                    password = config.password.toCharArray()
                }
            }
            nextClient.connect(options).waitForCompletion(10_000L)
            if (!nextClient.isConnected) {
                return@withContext Result.failure(
                    IllegalStateException("MQTT client did not connect")
                )
            }
            nextClient.disconnect().waitForCompletion(2_000L)
            Result.success(Unit)
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            try {
                client?.close()
            } catch (_: Exception) {
            }
        }
    }
}

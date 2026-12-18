package com.minerphone.original.mqtt

import com.minerphone.original.core.mqtt.DiscoveryMessage
import com.minerphone.original.core.mqtt.MqttConfig
import com.minerphone.original.core.mqtt.MqttTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.eclipse.paho.client.mqttv3.IMqttActionListener
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.IMqttToken
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence

class MqttPublisher(
    private val config: MqttConfig,
    private val discovery: List<DiscoveryMessage>,
    private val telemetryProvider: () -> MqttTelemetry?
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var client: MqttAsyncClient? = null
    private var publishJob: Job? = null

    @Volatile
    private var started = false

    fun start() {
        synchronized(this) {
            if (started) {
                return
            }
            if (!config.enabled) {
                MqttStateStore.setState(MqttConnectionState.DISABLED)
                return
            }

            val validation = config.validate()
            if (validation != null) {
                MqttStateStore.setState(
                    state = MqttConnectionState.ERROR,
                    broker = config.displayBroker(),
                    clientId = config.cleanClientId(),
                    error = validation
                )
                return
            }

            started = true
            MqttStateStore.setState(
                state = MqttConnectionState.CONNECTING,
                broker = config.displayBroker(),
                clientId = config.cleanClientId()
            )

            try {
                val nextClient = MqttAsyncClient(
                    config.brokerUri(),
                    config.cleanClientId(),
                    MemoryPersistence()
                )
                nextClient.setCallback(callback)
                client = nextClient
                nextClient.connect(
                    connectOptions(),
                    null,
                    object : IMqttActionListener {
                        override fun onSuccess(asyncActionToken: IMqttToken?) = Unit

                        override fun onFailure(
                            asyncActionToken: IMqttToken?,
                            exception: Throwable?
                        ) {
                            synchronized(this@MqttPublisher) {
                                if (started) {
                                    MqttStateStore.error(
                                        exception?.message
                                            ?: "MQTT connection failed"
                                    )
                                }
                            }
                        }
                    }
                )
            } catch (error: Exception) {
                val failedClient = client
                client = null
                try {
                    failedClient?.close()
                } catch (_: Exception) {
                }
                MqttStateStore.error(
                    error.message ?: error::class.simpleName
                )
            }

            publishJob = scope.launch {
                val intervalMillis = config.intervalSeconds
                    .coerceIn(5, 3600)
                    .toLong() * 1_000L
                while (isActive) {
                    delay(intervalMillis)
                    publishNow()
                }
            }
        }
    }

    fun publishNow() {
        if (!started) {
            return
        }
        val telemetry = telemetryProvider() ?: return
        scope.launch {
            publishRaw(
                topic = config.stateTopic(),
                payload = telemetry.toJson(),
                retained = false
            )
        }
    }

    fun stop() {
        var current: MqttAsyncClient? = null
        synchronized(this) {
            if (!started) {
                MqttStateStore.setState(
                    if (config.enabled) {
                        MqttConnectionState.IDLE
                    } else {
                        MqttConnectionState.DISABLED
                    }
                )
                return
            }

            started = false
            publishJob?.cancel()
            publishJob = null
            scope.cancel()
            current = client
            client = null
            MqttStateStore.setState(
                if (config.enabled) {
                    MqttConnectionState.IDLE
                } else {
                    MqttConnectionState.DISABLED
                }
            )
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (current?.isConnected == true) {
                    try {
                        current.publish(
                            config.availabilityTopic(),
                            MqttMessage(
                                "offline".toByteArray(Charsets.UTF_8)
                            ).apply {
                                qos = 1
                                isRetained = true
                            }
                        ).waitForCompletion(1_000L)
                    } catch (_: Exception) {
                    }
                    try {
                        current.disconnectForcibly(0, 1_000L, false)
                    } catch (_: Exception) {
                    }
                }
            } finally {
                try {
                    current?.close(true)
                } catch (_: Exception) {
                }
            }
        }
    }

    private val callback = object : MqttCallbackExtended {
        override fun connectComplete(reconnect: Boolean, serverURI: String?) {
            synchronized(this@MqttPublisher) {
                if (!started) {
                    return
                }
                MqttStateStore.setState(
                    state = MqttConnectionState.CONNECTED,
                    broker = config.displayBroker(),
                    clientId = config.cleanClientId()
                )
                scope.launch {
                    publishRaw(
                        topic = config.availabilityTopic(),
                        payload = "online",
                        retained = true
                    )
                    if (config.discoveryEnabled) {
                        discovery.forEach { message ->
                            publishRaw(
                                topic = message.topic,
                                payload = message.payload,
                                retained = true
                            )
                        }
                    }
                    publishNow()
                }
            }
        }

        override fun connectionLost(cause: Throwable?) {
            synchronized(this@MqttPublisher) {
                if (started) {
                    MqttStateStore.setState(
                        state = MqttConnectionState.RECONNECTING,
                        error = cause?.message ?: "MQTT connection lost"
                    )
                }
            }
        }

        override fun messageArrived(topic: String?, message: MqttMessage?) = Unit

        override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
    }

    private fun connectOptions(): MqttConnectOptions = MqttConnectOptions().apply {
        isAutomaticReconnect = true
        isCleanSession = true
        connectionTimeout = 10
        keepAliveInterval = 30
        maxInflight = 50
        setWill(
            config.availabilityTopic(),
            "offline".toByteArray(Charsets.UTF_8),
            1,
            true
        )
        if (config.username.isNotBlank()) {
            userName = config.username
        }
        if (config.password.isNotEmpty()) {
            password = config.password.toCharArray()
        }
    }

    private fun publishRaw(
        topic: String,
        payload: String,
        retained: Boolean
    ) {
        val current = client ?: return
        if (!current.isConnected) {
            return
        }

        try {
            val message = MqttMessage(payload.toByteArray(Charsets.UTF_8)).apply {
                qos = 1
                isRetained = retained
            }
            current.publish(
                topic,
                message,
                null,
                object : IMqttActionListener {
                    override fun onSuccess(asyncActionToken: IMqttToken?) {
                        MqttStateStore.published()
                    }

                    override fun onFailure(
                        asyncActionToken: IMqttToken?,
                        exception: Throwable?
                    ) {
                        MqttStateStore.setError(
                            exception?.message ?: "MQTT publish failed"
                        )
                    }
                }
            )
        } catch (error: Exception) {
            MqttStateStore.setError(
                error.message ?: "MQTT publish failed"
            )
        }
    }
}

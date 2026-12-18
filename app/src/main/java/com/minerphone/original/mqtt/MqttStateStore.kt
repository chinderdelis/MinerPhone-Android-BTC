package com.minerphone.original.mqtt

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class MqttConnectionState {
    DISABLED,
    IDLE,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ERROR
}

data class MqttStatus(
    val state: MqttConnectionState = MqttConnectionState.DISABLED,
    val lastError: String? = null,
    val lastPublishedAtMillis: Long? = null,
    val broker: String? = null,
    val clientId: String? = null
)

object MqttStateStore {
    private val mutableStatus = MutableStateFlow(MqttStatus())

    val status: StateFlow<MqttStatus> = mutableStatus.asStateFlow()

    fun setState(
        state: MqttConnectionState,
        broker: String? = null,
        clientId: String? = null,
        error: String? = null
    ) {
        val current = mutableStatus.value
        mutableStatus.value = current.copy(
            state = state,
            broker = broker ?: current.broker,
            clientId = clientId ?: current.clientId,
            lastError = error
        )
    }

    fun published() {
        mutableStatus.value = mutableStatus.value.copy(
            lastPublishedAtMillis = System.currentTimeMillis(),
            lastError = null
        )
    }

    fun error(message: String?) {
        mutableStatus.value = mutableStatus.value.copy(
            state = MqttConnectionState.ERROR,
            lastError = message
        )
    }

    fun setError(message: String?) {
        mutableStatus.value = mutableStatus.value.copy(
            lastError = message
        )
    }
}

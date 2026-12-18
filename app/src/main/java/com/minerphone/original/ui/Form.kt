package com.minerphone.original.ui

import com.minerphone.original.config.MiningSettings
import com.minerphone.original.core.crypto.AddressScript
import com.minerphone.original.core.mqtt.MqttConfig

/** Settings as typed by the user; numbers stay text until they are saved. */
data class Form(
    val host: String,
    val port: String,
    val backupHost: String,
    val backupPort: String,
    val username: String,
    val minPayout: String,
    val password: String,
    val backupPassword: String,
    val workers: String,
    val autoWorkers: Boolean,
    val priorityBoost: Boolean,
    val useGpu: Boolean,
    val armEngine: String,
    val keepScreenOn: Boolean,
    val startOnBoot: Boolean,
    val mqtt: MqttConfig,
    val mqttPort: String,
    val mqttInterval: String
) {
    // The payout check needs a real address to look for in the coinbase.
    val addressValid: Boolean
        get() = AddressScript.forUsername(username.trim()) != null

    val poolValid: Boolean
        get() = host.isNotBlank() && validPort(port) && addressValid

    fun maxWorkers(cores: Int): Int = (workers.toIntOrNull() ?: 1).coerceIn(1, cores)

    fun mqttConfig(): MqttConfig = mqtt.copy(
        port = mqttPort.toIntOrNull() ?: 1883,
        intervalSeconds = mqttInterval.toIntOrNull() ?: 30
    )

    fun toSettings(cores: Int) = MiningSettings(
        host = host.trim(),
        port = port.toIntOrNull() ?: 0,
        backupHost = backupHost.trim(),
        backupPort = backupPort.toIntOrNull() ?: 0,
        username = username.trim(),
        minPayoutPercent = (minPayout.toIntOrNull() ?: 98).coerceIn(0, 100),
        password = password,
        backupPassword = backupPassword,
        workers = maxWorkers(cores),
        autoWorkers = autoWorkers,
        workerPriorityBoost = priorityBoost,
        useGpu = useGpu,
        armEngine = armEngine,
        keepScreenOn = keepScreenOn,
        startOnBoot = startOnBoot,
        mqtt = mqttConfig()
    )

    companion object {
        fun validPort(text: String): Boolean = text.toIntOrNull() in 1..65535

        fun from(settings: MiningSettings, defaultClientId: String) = Form(
            host = settings.host,
            port = settings.port.toString(),
            backupHost = settings.backupHost,
            backupPort = settings.backupPort.toString(),
            username = settings.username,
            minPayout = settings.minPayoutPercent.toString(),
            password = settings.password,
            backupPassword = settings.backupPassword,
            workers = settings.workers.toString(),
            autoWorkers = settings.autoWorkers,
            priorityBoost = settings.workerPriorityBoost,
            useGpu = settings.useGpu,
            armEngine = settings.armEngine,
            keepScreenOn = settings.keepScreenOn,
            startOnBoot = settings.startOnBoot,
            mqtt = settings.mqtt.copy(
                clientId = settings.mqtt.clientId.ifBlank { defaultClientId }
            ),
            mqttPort = settings.mqtt.port.toString(),
            mqttInterval = settings.mqtt.intervalSeconds.toString()
        )
    }
}

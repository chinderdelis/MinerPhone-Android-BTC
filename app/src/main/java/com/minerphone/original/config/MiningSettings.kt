package com.minerphone.original.config

import com.minerphone.original.core.mqtt.MqttConfig

data class MiningSettings(
    val host: String = "public-pool.io",
    val port: Int = 3333,
    val backupHost: String = "",
    val backupPort: Int = 3333,
    val username: String = "",
    val minPayoutPercent: Int = 98,
    val password: String = "x",
    val backupPassword: String = "",
    val workers: Int = Runtime.getRuntime().availableProcessors(),
    val autoWorkers: Boolean = true,
    val workerPriorityBoost: Boolean = false,
    val useGpu: Boolean = false,
    val armEngine: String = "auto",
    val keepScreenOn: Boolean = false,
    val startOnBoot: Boolean = false,
    val mqtt: MqttConfig = MqttConfig()
)

package com.minerphone.original.config

import android.content.Context
import com.minerphone.original.core.mqtt.MqttConfig

class SettingsRepository(context: Context) {
    private val preferences = context.getSharedPreferences(
        "mining-settings",
        Context.MODE_PRIVATE
    )

    fun load(): MiningSettings {
        val defaults = MiningSettings()
        return MiningSettings(
            host = preferences.getString(KEY_HOST, defaults.host) ?: defaults.host,
            port = preferences.getInt(KEY_PORT, defaults.port),
            backupHost = preferences.getString(
                KEY_BACKUP_HOST,
                defaults.backupHost
            ) ?: defaults.backupHost,
            backupPort = preferences.getInt(
                KEY_BACKUP_PORT,
                defaults.backupPort
            ),
            username = preferences.getString(
                KEY_USERNAME,
                defaults.username
            ) ?: defaults.username,
            minPayoutPercent = preferences.getInt(
                KEY_MIN_PAYOUT_PERCENT,
                defaults.minPayoutPercent
            ),
            password = preferences.getString(
                KEY_PASSWORD,
                defaults.password
            ) ?: defaults.password,
            backupPassword = preferences.getString(
                KEY_BACKUP_PASSWORD,
                defaults.backupPassword
            ) ?: defaults.backupPassword,
            workers = preferences.getInt(KEY_WORKERS, defaults.workers),
            autoWorkers = preferences.getBoolean(
                KEY_AUTO_WORKERS,
                defaults.autoWorkers
            ),
            workerPriorityBoost = preferences.getBoolean(
                KEY_WORKER_PRIORITY_BOOST,
                defaults.workerPriorityBoost
            ),
            useGpu = preferences.getBoolean(KEY_USE_GPU, defaults.useGpu),
            armEngine = preferences.getString(KEY_ARM_ENGINE, defaults.armEngine)
                ?: defaults.armEngine,
            keepScreenOn = preferences.getBoolean(
                KEY_KEEP_SCREEN_ON,
                defaults.keepScreenOn
            ),
            startOnBoot = preferences.getBoolean(KEY_START_ON_BOOT, false),
            mqtt = MqttConfig(
                enabled = preferences.getBoolean(
                    KEY_MQTT_ENABLED,
                    defaults.mqtt.enabled
                ),
                host = preferences.getString(
                    KEY_MQTT_HOST,
                    defaults.mqtt.host
                ) ?: defaults.mqtt.host,
                port = preferences.getInt(
                    KEY_MQTT_PORT,
                    defaults.mqtt.port
                ),
                username = preferences.getString(
                    KEY_MQTT_USERNAME,
                    defaults.mqtt.username
                ) ?: defaults.mqtt.username,
                password = preferences.getString(
                    KEY_MQTT_PASSWORD,
                    defaults.mqtt.password
                ) ?: defaults.mqtt.password,
                clientId = preferences.getString(
                    KEY_MQTT_CLIENT_ID,
                    defaults.mqtt.clientId
                ) ?: defaults.mqtt.clientId,
                topicPrefix = preferences.getString(
                    KEY_MQTT_TOPIC_PREFIX,
                    defaults.mqtt.topicPrefix
                ) ?: defaults.mqtt.topicPrefix,
                intervalSeconds = preferences.getInt(
                    KEY_MQTT_INTERVAL_SECONDS,
                    defaults.mqtt.intervalSeconds
                ),
                discoveryEnabled = preferences.getBoolean(
                    KEY_MQTT_DISCOVERY_ENABLED,
                    defaults.mqtt.discoveryEnabled
                )
            )
        )
    }

    fun save(settings: MiningSettings) {
        preferences.edit()
            .putString(KEY_HOST, settings.host)
            .putInt(KEY_PORT, settings.port)
            .putString(KEY_BACKUP_HOST, settings.backupHost)
            .putInt(KEY_BACKUP_PORT, settings.backupPort)
            .putString(KEY_USERNAME, settings.username)
            .putInt(KEY_MIN_PAYOUT_PERCENT, settings.minPayoutPercent)
            .putString(KEY_PASSWORD, settings.password)
            .putString(KEY_BACKUP_PASSWORD, settings.backupPassword)
            .putInt(KEY_WORKERS, settings.workers)
            .putBoolean(KEY_AUTO_WORKERS, settings.autoWorkers)
            .putBoolean(
                KEY_WORKER_PRIORITY_BOOST,
                settings.workerPriorityBoost
            )
            .putBoolean(KEY_USE_GPU, settings.useGpu)
            .putString(KEY_ARM_ENGINE, settings.armEngine)
            .putBoolean(KEY_KEEP_SCREEN_ON, settings.keepScreenOn)
            .putBoolean(KEY_START_ON_BOOT, settings.startOnBoot)
            .putBoolean(KEY_MQTT_ENABLED, settings.mqtt.enabled)
            .putString(KEY_MQTT_HOST, settings.mqtt.host)
            .putInt(KEY_MQTT_PORT, settings.mqtt.port)
            .putString(KEY_MQTT_USERNAME, settings.mqtt.username)
            .putString(KEY_MQTT_PASSWORD, settings.mqtt.password)
            .putString(KEY_MQTT_CLIENT_ID, settings.mqtt.clientId)
            .putString(KEY_MQTT_TOPIC_PREFIX, settings.mqtt.topicPrefix)
            .putInt(KEY_MQTT_INTERVAL_SECONDS, settings.mqtt.intervalSeconds)
            .putBoolean(
                KEY_MQTT_DISCOVERY_ENABLED,
                settings.mqtt.discoveryEnabled
            )
            .apply()
    }

    private companion object {
        const val KEY_HOST = "host"
        const val KEY_PORT = "port"
        const val KEY_BACKUP_HOST = "backupHost"
        const val KEY_BACKUP_PORT = "backupPort"
        const val KEY_USERNAME = "username"
        const val KEY_MIN_PAYOUT_PERCENT = "minPayoutPercent"
        const val KEY_PASSWORD = "password"
        const val KEY_BACKUP_PASSWORD = "backupPassword"
        const val KEY_WORKERS = "workers"
        const val KEY_AUTO_WORKERS = "autoWorkers"
        const val KEY_WORKER_PRIORITY_BOOST = "workerPriorityBoost"
        const val KEY_USE_GPU = "useGpu"
        const val KEY_ARM_ENGINE = "armEngine"
        const val KEY_KEEP_SCREEN_ON = "keepScreenOn"
        const val KEY_START_ON_BOOT = "startOnBoot"
        const val KEY_MQTT_ENABLED = "mqttEnabled"
        const val KEY_MQTT_HOST = "mqttHost"
        const val KEY_MQTT_PORT = "mqttPort"
        const val KEY_MQTT_USERNAME = "mqttUsername"
        const val KEY_MQTT_PASSWORD = "mqttPassword"
        const val KEY_MQTT_CLIENT_ID = "mqttClientId"
        const val KEY_MQTT_TOPIC_PREFIX = "mqttTopicPrefix"
        const val KEY_MQTT_INTERVAL_SECONDS = "mqttIntervalSeconds"
        const val KEY_MQTT_DISCOVERY_ENABLED = "mqttDiscoveryEnabled"
    }
}

package com.minerphone.original.core.mqtt

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class DiscoveryMessage(
    val topic: String,
    val payload: String
)

class MqttDiscovery(
    private val config: MqttConfig,
    private val model: String,
    private val softwareVersion: String
) {
    fun messages(): List<DiscoveryMessage> {
        val clientId = config.cleanClientId()
        val device = buildJsonObject {
            put("ids", buildJsonArray { add(JsonPrimitive(clientId)) })
            put("name", "MinerPhone ${clientId.takeLast(8)}")
            put("mf", "MinerPhone")
            put("mdl", model)
            put("sw", softwareVersion)
        }

        return listOf(
            sensor(
                key = "hashrate",
                name = "Hashrate",
                template = "{{ value_json.hashrate_khs }}",
                unit = "kH/s",
                stateClass = "measurement",
                icon = "mdi:pickaxe",
                device = device
            ),
            sensor(
                key = "workers",
                name = "Active workers",
                template = "{{ value_json.workers_active }}",
                stateClass = "measurement",
                icon = "mdi:cpu-64-bit",
                device = device
            ),
            sensor(
                key = "workers_configured",
                name = "Configured workers",
                template = "{{ value_json.workers_configured }}",
                stateClass = "measurement",
                icon = "mdi:cog",
                device = device
            ),
            sensor(
                key = "shares_submitted",
                name = "Shares submitted",
                template = "{{ value_json.shares_submitted }}",
                stateClass = "total_increasing",
                icon = "mdi:upload",
                device = device
            ),
            sensor(
                key = "shares_accepted",
                name = "Shares accepted",
                template = "{{ value_json.shares_accepted }}",
                stateClass = "total_increasing",
                icon = "mdi:check",
                device = device
            ),
            sensor(
                key = "shares_rejected",
                name = "Shares rejected",
                template = "{{ value_json.shares_rejected }}",
                stateClass = "total_increasing",
                icon = "mdi:close",
                device = device
            ),
            sensor(
                key = "block_candidates",
                name = "Block candidates",
                template = "{{ value_json.block_candidates }}",
                stateClass = "total_increasing",
                icon = "mdi:cube-outline",
                device = device
            ),
            sensor(
                key = "difficulty",
                name = "Pool difficulty",
                template = "{{ value_json.difficulty }}",
                stateClass = "measurement",
                icon = "mdi:tune",
                device = device
            ),
            sensor(
                key = "best_diff",
                name = "Best share difficulty",
                template = "{{ value_json.best_diff }}",
                stateClass = "measurement",
                icon = "mdi:trophy",
                device = device
            ),
            sensor(
                key = "session_hashes",
                name = "Session hashes",
                template = "{{ value_json.session_hashes }}",
                stateClass = "total_increasing",
                icon = "mdi:counter",
                device = device
            ),
            sensor(
                key = "lifetime_hashes",
                name = "Lifetime hashes",
                template = "{{ value_json.lifetime_hashes }}",
                stateClass = "total_increasing",
                icon = "mdi:counter",
                device = device
            ),
            sensor(
                key = "session_uptime",
                name = "Session uptime",
                template = "{{ value_json.session_uptime_s }}",
                unit = "s",
                deviceClass = "duration",
                icon = "mdi:timer-outline",
                device = device
            ),
            sensor(
                key = "pool",
                name = "Pool",
                template = "{{ value_json.pool }}",
                icon = "mdi:server-network",
                device = device
            ),
            sensor(
                key = "state",
                name = "Miner state",
                template = "{{ value_json.state }}",
                icon = "mdi:pickaxe",
                device = device
            ),
            sensor(
                key = "app_version",
                name = "App version",
                template = "{{ value_json.app_version }}",
                icon = "mdi:information-outline",
                entityCategory = "diagnostic",
                device = device
            ),
            binarySensor(
                key = "paused",
                name = "Paused",
                template = "{{ 'ON' if value_json.paused else 'OFF' }}",
                icon = "mdi:pause",
                device = device
            ),
            binarySensor(
                key = "using_backup",
                name = "Using backup pool",
                template = "{{ 'ON' if value_json.using_backup else 'OFF' }}",
                icon = "mdi:backup-restore",
                device = device
            )
        )
    }

    private fun sensor(
        key: String,
        name: String,
        template: String,
        unit: String? = null,
        deviceClass: String? = null,
        stateClass: String? = null,
        icon: String? = null,
        entityCategory: String? = null,
        device: JsonObject
    ): DiscoveryMessage = message(
        component = "sensor",
        key = key,
        name = name,
        template = template,
        unit = unit,
        deviceClass = deviceClass,
        stateClass = stateClass,
        icon = icon,
        entityCategory = entityCategory,
        device = device
    )

    private fun binarySensor(
        key: String,
        name: String,
        template: String,
        icon: String? = null,
        device: JsonObject
    ): DiscoveryMessage = message(
        component = "binary_sensor",
        key = key,
        name = name,
        template = template,
        icon = icon,
        device = device
    )

    private fun message(
        component: String,
        key: String,
        name: String,
        template: String,
        unit: String? = null,
        deviceClass: String? = null,
        stateClass: String? = null,
        icon: String? = null,
        entityCategory: String? = null,
        device: JsonObject
    ): DiscoveryMessage {
        val clientId = config.cleanClientId()
        val entityClientId = clientId
            .lowercase()
            .map { character ->
                if (character.isLetterOrDigit() || character == '_') {
                    character
                } else {
                    '_'
                }
            }
            .joinToString("")
        val payload = buildJsonObject {
            put("name", name)
            put("uniq_id", "${clientId}_$key")
            put("default_entity_id", "$component.${entityClientId}_$key")
            put("stat_t", config.stateTopic())
            put("avty_t", config.availabilityTopic())
            put("val_tpl", template)
            unit?.let { put("unit_of_meas", it) }
            deviceClass?.let { put("dev_cla", it) }
            stateClass?.let { put("stat_cla", it) }
            icon?.let { put("ic", it) }
            entityCategory?.let { put("ent_cat", it) }
            put("dev", device)
        }

        return DiscoveryMessage(
            topic = "homeassistant/$component/$clientId/$key/config",
            payload = json.encodeToString(JsonObject.serializer(), payload)
        )
    }

    private companion object {
        val json = Json {
            encodeDefaults = true
        }
    }
}

package com.minerphone.original.core.mqtt

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MqttDiscoveryTest {
    private val config = MqttConfig(
        enabled = true,
        host = "broker.local",
        port = 1883,
        clientId = "minerphone-test",
        topicPrefix = "minerphone"
    )

    @Test
    fun createsDiscoveryForAllMiningEntities() {
        val messages = MqttDiscovery(config, "Pixel", "0.1.0").messages()

        assertEquals(17, messages.size)
        assertTrue(
            messages.any {
                it.topic ==
                    "homeassistant/sensor/minerphone-test/best_diff/config"
            }
        )
        assertTrue(
            messages.any {
                it.topic ==
                    "homeassistant/sensor/minerphone-test/workers_configured/config"
            }
        )
        assertTrue(
            messages.any {
                it.topic ==
                    "homeassistant/binary_sensor/minerphone-test/paused/config"
            }
        )
    }

    @Test
    fun discoveryPayloadPointsToStateAndAvailabilityTopics() {
        val message = MqttDiscovery(config, "Pixel", "0.1.0")
            .messages()
            .first {
                it.topic ==
                    "homeassistant/sensor/minerphone-test/best_diff/config"
            }
        val payload = Json.parseToJsonElement(message.payload).jsonObject

        assertEquals(
            "minerphone/minerphone-test/state",
            payload["stat_t"]!!.jsonPrimitive.content
        )
        assertEquals(
            "minerphone/minerphone-test/status",
            payload["avty_t"]!!.jsonPrimitive.content
        )
        assertEquals(
            "minerphone-test_best_diff",
            payload["uniq_id"]!!.jsonPrimitive.content
        )
        assertEquals(
            "sensor.minerphone_test_best_diff",
            payload["default_entity_id"]!!.jsonPrimitive.content
        )
        assertEquals(
            "measurement",
            payload["stat_cla"]!!.jsonPrimitive.content
        )

        val device = payload["dev"]!!.jsonObject
        assertEquals(
            "minerphone-test",
            device["ids"]!!.jsonArray[0].jsonPrimitive.content
        )
        assertEquals("Pixel", device["mdl"]!!.jsonPrimitive.content)
        assertEquals("0.1.0", device["sw"]!!.jsonPrimitive.content)
    }

    @Test
    fun binarySensorUsesOnOffTemplate() {
        val message = MqttDiscovery(config, "Pixel", "0.1.0")
            .messages()
            .first {
                it.topic ==
                    "homeassistant/binary_sensor/minerphone-test/paused/config"
            }
        val payload = Json.parseToJsonElement(message.payload).jsonObject

        assertEquals(
            "{{ 'ON' if value_json.paused else 'OFF' }}",
            payload["val_tpl"]!!.jsonPrimitive.content
        )
    }
}

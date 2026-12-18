package com.minerphone.original.core.mqtt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MqttConfigTest {
    @Test
    fun acceptsTcpAndMqttSchemes() {
        val tcp = config(host = "tcp://broker.local:1884")
        assertEquals("broker.local", tcp.normalizedHost())
        assertEquals(1884, tcp.resolvedPort())
        assertEquals("tcp://broker.local:1884", tcp.brokerUri())

        val mqtt = config(host = "mqtt://broker.local")
        assertEquals("broker.local", mqtt.normalizedHost())
        assertEquals(1883, mqtt.resolvedPort())
        assertEquals("tcp://broker.local:1883", mqtt.brokerUri())
    }

    @Test
    fun parsesHostPortAndIpv6() {
        val hostPort = config(host = "broker.local:1885")
        assertEquals("broker.local", hostPort.normalizedHost())
        assertEquals(1885, hostPort.resolvedPort())

        val ipv6 = config(host = "[::1]:1886")
        assertEquals("[::1]", ipv6.normalizedHost())
        assertEquals(1886, ipv6.resolvedPort())
        assertEquals("tcp://[::1]:1886", ipv6.brokerUri())
    }

    @Test
    fun rejectsTlsSchemes() {
        val validation = config(host = "ssl://broker.local:8883").validate()
        assertTrue(validation?.contains("TLS") == true)
    }

    @Test
    fun disabledConfigDoesNotRequireHost() {
        assertNull(MqttConfig(enabled = false).validate())
    }

    @Test
    fun validatesHostPortIntervalAndTopics() {
        assertEquals(
            "MQTT host is required",
            config(host = "").validate()
        )
        assertEquals(
            "MQTT port must be between 1 and 65535",
            config(host = "broker.local", port = 0).validate()
        )
        assertEquals(
            "MQTT interval must be between 5 and 3600 seconds",
            config(host = "broker.local", intervalSeconds = 2).validate()
        )
        assertTrue(
            config(host = "broker.local", topicPrefix = "miner/#")
                .validate()
                ?.contains("topic prefix") == true
        )
        assertTrue(
            config(host = "broker.local", clientId = "bad/id")
                .validate()
                ?.contains("client id") == true
        )
    }

    @Test
    fun buildsStableTopicsAndSanitizesClientId() {
        val value = config(
            host = "broker.local",
            clientId = "my phone/1",
            topicPrefix = "/miner/"
        )

        assertEquals("my_phone_1", value.cleanClientId())
        assertEquals("miner/my_phone_1", value.baseTopic())
        assertEquals("miner/my_phone_1/state", value.stateTopic())
        assertEquals("miner/my_phone_1/status", value.availabilityTopic())
    }

    @Test
    fun usesDefaultClientIdAndPrefix() {
        val value = config(host = "broker.local", clientId = "", topicPrefix = "")
        assertEquals("minerphone", value.cleanClientId())
        assertEquals("minerphone/minerphone", value.baseTopic())
    }

    private fun config(
        host: String,
        port: Int = 1883,
        clientId: String = "minerphone-test",
        topicPrefix: String = "minerphone",
        intervalSeconds: Int = 30
    ) = MqttConfig(
        enabled = true,
        host = host,
        port = port,
        clientId = clientId,
        topicPrefix = topicPrefix,
        intervalSeconds = intervalSeconds
    )
}

package com.minerphone.original.core.mqtt

data class MqttConfig(
    val enabled: Boolean = false,
    val host: String = "",
    val port: Int = 1883,
    val username: String = "",
    val password: String = "",
    val clientId: String = "",
    val topicPrefix: String = "minerphone",
    val intervalSeconds: Int = 30,
    val discoveryEnabled: Boolean = true
) {
    fun normalizedHost(): String {
        var value = stripScheme(host)
        value = value.substringBefore('/').substringBefore('?')
        if (value.startsWith("[")) {
            val end = value.indexOf(']')
            if (end > 0) {
                return value.substring(0, end + 1)
            }
        }
        val colon = value.lastIndexOf(':')
        if (colon > 0 && value.indexOf(':') == colon) {
            return value.substring(0, colon)
        }
        return value
    }

    fun resolvedPort(): Int {
        val value = stripScheme(host).substringBefore('/').substringBefore('?')
        if (value.startsWith("[")) {
            val end = value.indexOf(']')
            if (end > 0 && end + 1 < value.length && value[end + 1] == ':') {
                return value.substring(end + 2).toIntOrNull() ?: port
            }
            return port
        }
        val colon = value.lastIndexOf(':')
        if (colon > 0 && value.indexOf(':') == colon) {
            return value.substring(colon + 1).toIntOrNull() ?: port
        }
        return port
    }

    fun brokerUri(): String = "tcp://${normalizedHost()}:${resolvedPort()}"

    fun displayBroker(): String = "${normalizedHost()}:${resolvedPort()}"

    fun cleanClientId(): String = clientId
        .trim()
        .ifBlank { "minerphone" }
        .map { character ->
            if (character.isLetterOrDigit() || character == '-' || character == '_') {
                character
            } else {
                '_'
            }
        }
        .joinToString("")
        .take(64)

    fun cleanTopicPrefix(): String = topicPrefix
        .trim()
        .trim('/')
        .replace("#", "")
        .replace("+", "")
        .ifBlank { "minerphone" }

    fun baseTopic(): String = "${cleanTopicPrefix()}/${cleanClientId()}"

    fun stateTopic(): String = "${baseTopic()}/state"

    fun availabilityTopic(): String = "${baseTopic()}/status"

    fun validate(): String? {
        if (!enabled) {
            return null
        }

        val lowerHost = host.trim().lowercase()
        if (lowerHost.startsWith("ssl://") || lowerHost.startsWith("mqtts://")) {
            return "TLS is not supported; use tcp:// or mqtt://"
        }
        if (normalizedHost().isBlank()) {
            return "MQTT host is required"
        }
        if (normalizedHost().any(Char::isWhitespace)) {
            return "MQTT host is invalid"
        }
        if (resolvedPort() !in 1..65535) {
            return "MQTT port must be between 1 and 65535"
        }
        if (intervalSeconds !in 5..3600) {
            return "MQTT interval must be between 5 and 3600 seconds"
        }
        if (topicPrefix.contains('#') || topicPrefix.contains('+')) {
            return "MQTT topic prefix cannot contain # or +"
        }
        if (clientId.contains('/') ||
            clientId.contains('#') ||
            clientId.contains('+')
        ) {
            return "MQTT client id cannot contain /, # or +"
        }
        return null
    }

    private fun stripScheme(value: String): String {
        var result = value.trim()
        listOf("tcp://", "mqtt://", "ssl://", "mqtts://").forEach { scheme ->
            if (result.startsWith(scheme, ignoreCase = true)) {
                result = result.substring(scheme.length)
            }
        }
        return result
    }
}

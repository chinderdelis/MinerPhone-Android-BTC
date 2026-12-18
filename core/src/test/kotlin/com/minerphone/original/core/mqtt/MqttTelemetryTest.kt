package com.minerphone.original.core.mqtt

import com.minerphone.original.core.mining.MiningCoordinator
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MqttTelemetryTest {
    @Test
    fun mapsStatusAndLifetimeStatsToJson() {
        val status = MiningCoordinator.Status(
            connection = MiningCoordinator.ConnectionState.MINING,
            hashesPerSecond = 1_500.0,
            totalHashes = 100L,
            activeWorkers = 4,
            configuredWorkers = 6,
            difficulty = 0.001,
            backend = "native",
            sharesSubmitted = 3L,
            sharesAccepted = 2L,
            sharesRejected = 1L,
            bestShareDifficulty = 12.5,
            blockCandidates = 1L,
            sessionStartedAtMillis = 1_000L
        )
        val lifetime = MqttLifetime(
            totalHashes = 900L,
            sharesSubmitted = 8L,
            sharesAccepted = 6L,
            sharesRejected = 2L,
            blockCandidates = 3L,
            bestShareDifficulty = 20.0
        )

        val json = Json.parseToJsonElement(
            MqttTelemetry.from(
                status = status,
                lifetime = lifetime,
                deviceId = "minerphone-test",
                appVersion = "0.1.0",
                pool = "pool.local:3333",
                nowMillis = 61_000L
            ).toJson()
        ).jsonObject

        assertEquals("minerphone-test", json["device_id"]!!.jsonPrimitive.content)
        assertEquals("mining", json["state"]!!.jsonPrimitive.content)
        assertEquals("native", json["backend"]!!.jsonPrimitive.content)
        assertEquals("pool.local:3333", json["pool"]!!.jsonPrimitive.content)
        assertEquals(4L, json["workers"]!!.jsonPrimitive.long)
        assertEquals(4L, json["workers_active"]!!.jsonPrimitive.long)
        assertEquals(6L, json["workers_configured"]!!.jsonPrimitive.long)
        assertEquals(1_500.0, json["hashrate_hs"]!!.jsonPrimitive.double, 0.0)
        assertEquals(1.5, json["hashrate_khs"]!!.jsonPrimitive.double, 0.0)
        assertEquals(100L, json["session_hashes"]!!.jsonPrimitive.long)
        assertEquals(900L, json["lifetime_hashes"]!!.jsonPrimitive.long)
        assertEquals(8L, json["shares_submitted"]!!.jsonPrimitive.long)
        assertEquals(6L, json["shares_accepted"]!!.jsonPrimitive.long)
        assertEquals(2L, json["shares_rejected"]!!.jsonPrimitive.long)
        assertEquals(3L, json["session_shares_submitted"]!!.jsonPrimitive.long)
        assertEquals(2L, json["session_shares_accepted"]!!.jsonPrimitive.long)
        assertEquals(1L, json["session_shares_rejected"]!!.jsonPrimitive.long)
        assertEquals(20.0, json["best_diff"]!!.jsonPrimitive.double, 0.0)
        assertEquals(60L, json["session_uptime_s"]!!.jsonPrimitive.long)
        assertFalse(json["paused"]!!.jsonPrimitive.boolean)
        assertFalse(json["using_backup"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun clampsActiveWorkersToConfiguredCount() {
        val status = MiningCoordinator.Status(
            connection = MiningCoordinator.ConnectionState.MINING,
            activeWorkers = 6,
            configuredWorkers = 4
        )
        val json = Json.parseToJsonElement(
            MqttTelemetry.from(
                status = status,
                lifetime = MqttLifetime(),
                deviceId = "minerphone-test",
                appVersion = "0.1.0",
                pool = "pool.local:3333",
                nowMillis = 61_000L
            ).toJson()
        ).jsonObject

        assertEquals(4L, json["workers"]!!.jsonPrimitive.long)
        assertEquals(4L, json["workers_active"]!!.jsonPrimitive.long)
        assertEquals(4L, json["workers_configured"]!!.jsonPrimitive.long)
    }

    @Test
    fun pausedStatusWinsOverMiningState() {
        val status = MiningCoordinator.Status(
            connection = MiningCoordinator.ConnectionState.MINING,
            paused = true,
            pauseReason = "thermal",
            pauseUntilMillis = 90_000L,
            usingBackup = true
        )
        val json = Json.parseToJsonElement(
            MqttTelemetry.from(
                status = status,
                lifetime = MqttLifetime(),
                deviceId = "minerphone-test",
                appVersion = "0.1.0",
                pool = "backup.local:3333",
                nowMillis = 61_000L
            ).toJson()
        ).jsonObject

        assertEquals("paused", json["state"]!!.jsonPrimitive.content)
        assertEquals("thermal", json["pause_reason"]!!.jsonPrimitive.content)
        assertEquals(90_000L, json["pause_until_ms"]!!.jsonPrimitive.long)
        assertTrue(json["paused"]!!.jsonPrimitive.boolean)
        assertTrue(json["using_backup"]!!.jsonPrimitive.boolean)
    }
}

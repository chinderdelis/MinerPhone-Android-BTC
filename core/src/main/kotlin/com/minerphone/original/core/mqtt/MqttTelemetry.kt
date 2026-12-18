package com.minerphone.original.core.mqtt

import com.minerphone.original.core.mining.MiningCoordinator
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class MqttLifetime(
    val totalHashes: Long = 0L,
    val sharesSubmitted: Long = 0L,
    val sharesAccepted: Long = 0L,
    val sharesRejected: Long = 0L,
    val blockCandidates: Long = 0L,
    val bestShareDifficulty: Double = 0.0
)

@Serializable
data class MqttTelemetry(
    @SerialName("device_id")
    val deviceId: String,
    @SerialName("app_version")
    val appVersion: String,
    @SerialName("timestamp_ms")
    val timestampMillis: Long,
    @SerialName("state")
    val state: String,
    @SerialName("connection")
    val connection: String,
    @SerialName("backend")
    val backend: String,
    @SerialName("pool")
    val pool: String,
    @SerialName("using_backup")
    val usingBackup: Boolean,
    @SerialName("workers")
    val workers: Int,
    @SerialName("workers_active")
    val workersActive: Int,
    @SerialName("workers_configured")
    val workersConfigured: Int,
    @SerialName("hashrate_hs")
    val hashrateHs: Double,
    @SerialName("hashrate_khs")
    val hashrateKhs: Double,
    @SerialName("session_hashes")
    val sessionHashes: Long,
    @SerialName("lifetime_hashes")
    val lifetimeHashes: Long,
    @SerialName("shares_submitted")
    val sharesSubmitted: Long,
    @SerialName("shares_accepted")
    val sharesAccepted: Long,
    @SerialName("shares_rejected")
    val sharesRejected: Long,
    @SerialName("session_shares_submitted")
    val sessionSharesSubmitted: Long,
    @SerialName("session_shares_accepted")
    val sessionSharesAccepted: Long,
    @SerialName("session_shares_rejected")
    val sessionSharesRejected: Long,
    @SerialName("block_candidates")
    val blockCandidates: Long,
    @SerialName("difficulty")
    val difficulty: Double?,
    @SerialName("best_diff")
    val bestDifficulty: Double,
    @SerialName("paused")
    val paused: Boolean,
    @SerialName("pause_reason")
    val pauseReason: String?,
    @SerialName("pause_until_ms")
    val pauseUntilMillis: Long?,
    @SerialName("session_started_at_ms")
    val sessionStartedAtMillis: Long?,
    @SerialName("session_uptime_s")
    val sessionUptimeSeconds: Long
) {
    fun toJson(): String = json.encodeToString(this)

    companion object {
        private val json = Json {
            encodeDefaults = true
        }

        fun from(
            status: MiningCoordinator.Status,
            lifetime: MqttLifetime,
            deviceId: String,
            appVersion: String,
            pool: String,
            nowMillis: Long = System.currentTimeMillis()
        ): MqttTelemetry {
            val sessionStart = status.sessionStartedAtMillis
            val uptimeSeconds = if (sessionStart == null) {
                0L
            } else {
                ((nowMillis - sessionStart).coerceAtLeast(0L)) / 1_000L
            }
            val hashrate = status.hashesPerSecond.finiteOrZero()
            val bestDifficulty = maxOf(
                lifetime.bestShareDifficulty,
                status.bestShareDifficulty
            ).finiteOrZero()
            val configuredWorkers = status.configuredWorkers
            val activeWorkers = if (configuredWorkers > 0) {
                minOf(status.activeWorkers, configuredWorkers)
            } else {
                status.activeWorkers
            }

            return MqttTelemetry(
                deviceId = deviceId,
                appVersion = appVersion,
                timestampMillis = nowMillis,
                state = stateOf(status),
                connection = status.connection.name,
                backend = status.backend,
                pool = pool,
                usingBackup = status.usingBackup,
                workers = activeWorkers,
                workersActive = activeWorkers,
                workersConfigured = configuredWorkers,
                hashrateHs = hashrate,
                hashrateKhs = hashrate / 1_000.0,
                sessionHashes = status.totalHashes,
                lifetimeHashes = lifetime.totalHashes,
                sharesSubmitted = lifetime.sharesSubmitted,
                sharesAccepted = lifetime.sharesAccepted,
                sharesRejected = lifetime.sharesRejected,
                sessionSharesSubmitted = status.sharesSubmitted,
                sessionSharesAccepted = status.sharesAccepted,
                sessionSharesRejected = status.sharesRejected,
                blockCandidates = lifetime.blockCandidates,
                difficulty = status.difficulty?.takeIf { it.isFinite() },
                bestDifficulty = bestDifficulty,
                paused = status.paused,
                pauseReason = status.pauseReason,
                pauseUntilMillis = status.pauseUntilMillis,
                sessionStartedAtMillis = sessionStart,
                sessionUptimeSeconds = uptimeSeconds
            )
        }

        private fun Double.finiteOrZero(): Double =
            if (isFinite()) this else 0.0

        private fun stateOf(status: MiningCoordinator.Status): String = when {
            status.paused -> "paused"
            status.connection == MiningCoordinator.ConnectionState.MINING -> "mining"
            status.connection == MiningCoordinator.ConnectionState.READY -> "ready"
            status.connection == MiningCoordinator.ConnectionState.FAILED -> "failed"
            status.connection == MiningCoordinator.ConnectionState.DISCONNECTED -> "stopped"
            else -> "connecting"
        }
    }
}

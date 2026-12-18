package com.minerphone.original.service

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.minerphone.original.MainActivity
import com.minerphone.original.R
import com.minerphone.original.config.MiningSettings
import com.minerphone.original.config.MiningStats
import com.minerphone.original.config.SettingsRepository
import com.minerphone.original.config.StatsRepository
import com.minerphone.original.core.AppVersion
import com.minerphone.original.core.crypto.AddressScript
import com.minerphone.original.core.device.AdaptiveWorkerPolicy
import com.minerphone.original.core.device.WorkerBudget
import com.minerphone.original.core.device.WorkerSource
import com.minerphone.original.core.mining.MiningCoordinator
import com.minerphone.original.core.mining.MiningJob
import com.minerphone.original.core.mqtt.MqttConfig
import com.minerphone.original.core.mqtt.MqttDiscovery
import com.minerphone.original.core.mqtt.MqttLifetime
import com.minerphone.original.core.mqtt.MqttTelemetry
import com.minerphone.original.core.power.PowerCommand
import com.minerphone.original.core.power.PowerGovernor
import com.minerphone.original.core.power.PowerGuard
import com.minerphone.original.core.thermal.ThermalPolicy
import com.minerphone.original.device.AdaptiveWorkerController
import com.minerphone.original.device.CpuFrequencyMonitor
import com.minerphone.original.mining.GpuMiner
import com.minerphone.original.mining.MinerFactory
import com.minerphone.original.mqtt.MqttConnectionState
import com.minerphone.original.mqtt.MqttPublisher
import com.minerphone.original.mqtt.MqttStateStore
import com.minerphone.original.power.PowerGuardController
import com.minerphone.original.power.PowerMonitor
import com.minerphone.original.thermal.ThermalController
import com.minerphone.original.thermal.ThermalMonitor
import java.util.Locale

class MiningService : Service() {
    private var coordinator: MiningCoordinator? = null
    private var thermalController: ThermalController? = null
    private var powerGuardController: PowerGuardController? = null
    private var adaptiveWorkerController: AdaptiveWorkerController? = null
    private var workerBudget: WorkerBudget? = null
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var effectiveWorkers = 0

    private lateinit var statsRepository: StatsRepository
    @Volatile
    private var lifetimeStats = MiningStats()

    @Volatile
    private var lastStatus: MiningCoordinator.Status? = null
    private var lastNotifiedAt = 0L
    private val controlThread = HandlerThread("miner-control")
    private lateinit var control: Handler
    private var lastPersistAt = 0L
    private var mqttConfig = MqttConfig()
    private var mqttPublisher: MqttPublisher? = null
    private var primaryPool = ""
    private var backupPool = ""

    // While either controller throttles or pauses, the GPU gate stays closed so
    // the extra load cannot push the device further.
    @Volatile
    private var thermalThrottling = false

    @Volatile
    private var powerThrottling = false
    private var workerLimit = 1

    private fun onPowerCommand(command: PowerCommand) {
        when (command) {
            PowerCommand.Pause -> {
                powerThrottling = true
                coordinator?.pause("power")
            }
            is PowerCommand.Resume -> {
                powerThrottling = false
                applyWorkerSource(WorkerSource.POWER, command.workers)
                coordinator?.resume("power")
            }
            is PowerCommand.SetWorkers -> {
                powerThrottling = command.workers < workerLimit
                applyWorkerSource(WorkerSource.POWER, command.workers)
            }
        }
    }

    private val thermalListener = object : ThermalController.Listener {
        override fun onThrottle(workers: Int) = onControl {
            thermalThrottling = true
            applyWorkerSource(WorkerSource.THERMAL, workers)
        }

        override fun onPause() = onControl {
            thermalThrottling = true
            val remaining = thermalController?.pauseRemainingMillis()
            coordinator?.pause(
                "thermal",
                remaining?.let { System.currentTimeMillis() + it }
            )
        }

        override fun onResume(workers: Int) = onControl {
            thermalThrottling = false
            applyWorkerSource(WorkerSource.THERMAL, workers)
            coordinator?.resume("thermal")
        }

        override fun onRestore(workers: Int) = onControl {
            thermalThrottling = false
            applyWorkerSource(WorkerSource.THERMAL, workers)
        }
    }

    private val adaptiveListener = object : AdaptiveWorkerController.Listener {
        override fun onWorkers(workers: Int) = onControl {
            applyWorkerSource(WorkerSource.ADAPTIVE, workers)
        }
    }

    private val coordinatorListener = object : MiningCoordinator.Listener {
        override fun onStatus(status: MiningCoordinator.Status) = onControl {
            coordinator?.let { recordStatus(it.statusSnapshot) }
        }

        override fun onCandidate(job: MiningJob, nonce: Long, hash: ByteArray) = Unit

        override fun onShareSubmitted(id: Long, job: MiningJob, nonce: Long) = Unit

        override fun onError(error: Throwable) = onControl {
            if (coordinator == null) {
                return@onControl
            }
            val current = MiningStateStore.status.value
            val updated = current.copy(
                lastMessage = error.message ?: error::class.simpleName
            )
            MiningStateStore.update(updated)
            updateNotification(updated)
        }
    }

    override fun onCreate() {
        super.onCreate()
        controlThread.start()
        control = Handler(controlThread.looper)
        createNotificationChannel()
        statsRepository = StatsRepository(this)
        lifetimeStats = statsRepository.load()
        MiningStateStore.updateStats(lifetimeStats)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                // Must happen on every start, also when the settings are rejected.
                startForegroundCompat(MiningStateStore.status.value)
                onControl { startMining(intent, startId) }
                return START_REDELIVER_INTENT
            }
            ACTION_STOP -> onControl { stopMining() }
            ACTION_PAUSE -> onControl {
                coordinator?.pause() ?: stopSelf(startId)
            }
            ACTION_RESUME -> onControl {
                coordinator?.resume() ?: stopSelf(startId)
            }
        }

        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        onControl { stopMining() }
        // Reached only if Android ever caps this service type.
        stopSelf()
    }

    private fun onControl(block: () -> Unit) {
        control.post(block)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        onControl {
            release()
            controlThread.quitSafely()
        }
        super.onDestroy()
    }

    private fun release() {
        adaptiveWorkerController?.stop()
        adaptiveWorkerController = null
        thermalThrottling = false
        powerThrottling = false
        powerGuardController?.stop()
        powerGuardController = null
        thermalController?.stop()
        thermalController = null
        workerBudget = null
        coordinator?.stop()
        coordinator = null
        mqttPublisher?.stop()
        mqttPublisher = null
        persistStats()
        releaseWakeLock()
    }

    private fun startMining(intent: Intent, startId: Int) {
        val host = intent.getStringExtra(EXTRA_HOST)?.trim().orEmpty()
        val username = intent.getStringExtra(EXTRA_USERNAME)?.trim().orEmpty()
        val password = intent.getStringExtra(EXTRA_PASSWORD).orEmpty()
        val port = intent.getIntExtra(EXTRA_PORT, DEFAULT_PORT)
        val backupHost = intent.getStringExtra(EXTRA_BACKUP_HOST)?.trim().orEmpty()
        val backupPort = intent.getIntExtra(EXTRA_BACKUP_PORT, 0)
        val backupPassword = intent.getStringExtra(EXTRA_BACKUP_PASSWORD).orEmpty()
        val availableProcessors = Runtime.getRuntime().availableProcessors()
        val maxWorkers = intent.getIntExtra(EXTRA_WORKERS, 1)
            .coerceIn(1, availableProcessors)
        val automaticWorkers = intent.getBooleanExtra(EXTRA_AUTO_WORKERS, false)
        val priorityBoost = intent.getBooleanExtra(
            EXTRA_WORKER_PRIORITY_BOOST,
            false
        )
        val useGpu = intent.getBooleanExtra(EXTRA_USE_GPU, false)
        val armEngine = intent.getStringExtra(EXTRA_ARM_ENGINE)
            ?: MinerFactory.ENGINE_AUTO
        // Automatic mode starts at the limit and lets the adaptive policy back off.
        val initialWorkers = maxWorkers
        workerLimit = maxWorkers
        thermalThrottling = false
        powerThrottling = false
        val mqtt = SettingsRepository(this).load().mqtt
        mqttConfig = mqtt
        primaryPool = "$host:$port"
        backupPool = if (backupHost.isNotBlank() && backupPort in 1..65535) {
            "$backupHost:$backupPort"
        } else {
            ""
        }

        if (host.isEmpty() || username.isEmpty() || port !in 1..65535) {
            MiningStateStore.update(
                MiningCoordinator.Status(
                    connection = MiningCoordinator.ConnectionState.FAILED,
                    lastMessage = "invalid pool configuration"
                )
            )
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return
        }

        val payoutScript = AddressScript.forUsername(username)
        val minPayoutPercent = intent.getIntExtra(
            EXTRA_MIN_PAYOUT_PERCENT,
            DEFAULT_MIN_PAYOUT_PERCENT
        ).coerceIn(0, 100)
        if (payoutScript == null) {
            MiningStateStore.update(
                MiningCoordinator.Status(
                    connection = MiningCoordinator.ConnectionState.FAILED,
                    lastMessage = "username must be a Bitcoin address " +
                        "so payouts can be verified"
                )
            )
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return
        }

        val selectedMiner = MinerFactory.create(armEngine)
        val sidecarMiner = if (useGpu) {
            MinerFactory.createGpuSidecar()
        } else {
            null
        }
        val initialStatus = MiningCoordinator.Status(
            connection = MiningCoordinator.ConnectionState.CONNECTING,
            backend = if (sidecarMiner != null) {
                "${selectedMiner.backendName()}+${sidecarMiner.backendName()}"
            } else {
                selectedMiner.backendName()
            },
            lastMessage = "starting $host:$port"
        )
        MiningStateStore.update(initialStatus)
        ServiceState.setMining(this, true)
        updateNotification(initialStatus)
        acquireWakeLock()

        adaptiveWorkerController?.stop()
        adaptiveWorkerController = null
        thermalThrottling = false
        powerThrottling = false
        powerGuardController?.stop()
        powerGuardController = null
        thermalController?.stop()
        thermalController = null
        workerBudget = null
        coordinator?.stop()
        coordinator = null
        mqttPublisher?.stop()
        mqttPublisher = null
        lastStatus = null

        val nextCoordinator = MiningCoordinator(
            miner = selectedMiner,
            sidecarMiner = sidecarMiner,
            sidecarGate = { !thermalThrottling && !powerThrottling },
            listener = coordinatorListener,
            workerCount = initialWorkers,
            suggestedDifficulty = SUGGESTED_DIFFICULTY,
            workerThreadCustomizer = {
                if (priorityBoost) {
                    Process.setThreadPriority(
                        Process.THREAD_PRIORITY_BACKGROUND - 1
                    )
                } else {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_LOWEST)
                }
            },
            payoutScript = payoutScript,
            minimumPayoutShare = minPayoutPercent / 100.0
        )
        coordinator = nextCoordinator
        nextCoordinator.start(
            MiningCoordinator.Config(
                host = host,
                port = port,
                username = username,
                password = password,
                backupHost = backupHost.ifBlank { null },
                backupPort = backupPort,
                backupPassword = backupPassword.ifBlank { null }
            )
        )
        startMqtt(mqtt)

        val nextBudget = WorkerBudget(maxWorkers)
        nextBudget.set(WorkerSource.ADAPTIVE, initialWorkers)
        workerBudget = nextBudget
        effectiveWorkers = initialWorkers

        val nextThermalController = ThermalController(
            monitor = ThermalMonitor(this),
            policy = ThermalPolicy(maxWorkers = maxWorkers),
            listener = thermalListener
        )
        thermalController = nextThermalController
        nextThermalController.start(maxWorkers)

        val nextPowerGuardController = PowerGuardController(
            monitor = PowerMonitor(this),
            governor = PowerGovernor(PowerGuard(maxWorkers = maxWorkers), maxWorkers),
            listener = { command -> onControl { onPowerCommand(command) } }
        )
        powerGuardController = nextPowerGuardController
        nextPowerGuardController.start()

        if (!automaticWorkers) {
            return
        }
        val nextAdaptiveController = AdaptiveWorkerController(
            thermalMonitor = ThermalMonitor(this),
            frequencyMonitor = CpuFrequencyMonitor(),
            policy = AdaptiveWorkerPolicy(
                minWorkers = (initialWorkers / 2).coerceAtLeast(1),
                maxWorkers = maxWorkers
            ),
            listener = adaptiveListener
        )
        adaptiveWorkerController = nextAdaptiveController
        nextAdaptiveController.start(initialWorkers)
    }

    private fun stopMining() {
        ServiceState.setMining(this, false)
        adaptiveWorkerController?.stop()
        adaptiveWorkerController = null
        thermalThrottling = false
        powerThrottling = false
        powerGuardController?.stop()
        powerGuardController = null
        thermalController?.stop()
        thermalController = null
        workerBudget = null
        coordinator?.let {
            it.stop()
            recordStatus(it.statusSnapshot)
        }
        coordinator = null
        mqttPublisher?.stop()
        mqttPublisher = null
        persistStats()
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun applyWorkerSource(source: WorkerSource, workers: Int) {
        val budget = workerBudget ?: return
        applyEffectiveWorkers(budget.set(source, workers))
    }

    private fun applyEffectiveWorkers(workers: Int) {
        if (workers == effectiveWorkers) {
            return
        }
        effectiveWorkers = workers
        coordinator?.setWorkerCount(workers)
    }

    private fun recordStatus(rawStatus: MiningCoordinator.Status) {
        val status = withEffectiveWorkers(rawStatus)
        val previous = lastStatus
        if (previous != null) {
            val totalDelta = (status.totalHashes - previous.totalHashes)
                .coerceAtLeast(0L)
            val submittedDelta = (status.sharesSubmitted - previous.sharesSubmitted)
                .coerceAtLeast(0L)
            val acceptedDelta = (status.sharesAccepted - previous.sharesAccepted)
                .coerceAtLeast(0L)
            val rejectedDelta = (status.sharesRejected - previous.sharesRejected)
                .coerceAtLeast(0L)
            val blockDelta = (status.blockCandidates - previous.blockCandidates)
                .coerceAtLeast(0L)
            val nextBestDifficulty = maxOf(
                lifetimeStats.bestShareDifficulty,
                status.bestShareDifficulty
            )

            if (totalDelta != 0L ||
                submittedDelta != 0L ||
                acceptedDelta != 0L ||
                rejectedDelta != 0L ||
                blockDelta != 0L ||
                nextBestDifficulty > lifetimeStats.bestShareDifficulty
            ) {
                var nextStats = lifetimeStats.copy(
                    totalHashes = lifetimeStats.totalHashes + totalDelta,
                    sharesSubmitted = lifetimeStats.sharesSubmitted + submittedDelta,
                    sharesAccepted = lifetimeStats.sharesAccepted + acceptedDelta,
                    sharesRejected = lifetimeStats.sharesRejected + rejectedDelta,
                    bestShareDifficulty = nextBestDifficulty,
                    blockCandidates = lifetimeStats.blockCandidates + blockDelta
                )
                if (blockDelta > 0L) {
                    status.lastBlockCandidateNonce?.let { nonce ->
                        nextStats = nextStats.copy(
                            lastBlockCandidateNonce = nonce,
                            lastBlockCandidateAtMillis = System.currentTimeMillis()
                        )
                    }
                }
                lifetimeStats = nextStats
                MiningStateStore.updateStats(lifetimeStats)
            }
        }

        lastStatus = status
        MiningStateStore.update(status)

        val mqttImportant = previous == null ||
            previous.connection != status.connection ||
            previous.paused != status.paused ||
            previous.usingBackup != status.usingBackup ||
            previous.bestShareDifficulty != status.bestShareDifficulty ||
            previous.activeWorkers != status.activeWorkers ||
            previous.configuredWorkers != status.configuredWorkers
        if (mqttImportant) {
            mqttPublisher?.publishNow()
        }
        val screenOn = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isInteractive
        val notifyEvery = if (screenOn) 5_000L else 30_000L
        val changed = previous == null ||
            previous.connection != status.connection ||
            previous.paused != status.paused
        if (status.sessionStartedAtMillis != null &&
            (changed || SystemClock.elapsedRealtime() - lastNotifiedAt >= notifyEvery)
        ) {
            lastNotifiedAt = SystemClock.elapsedRealtime()
            updateNotification(status)
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastPersistAt >= STATS_PERSIST_INTERVAL_MS) {
            statsRepository.save(lifetimeStats)
            lastPersistAt = now
        }
    }

    private fun withEffectiveWorkers(
        status: MiningCoordinator.Status
    ): MiningCoordinator.Status {
        if (effectiveWorkers <= 0) {
            return status
        }
        return status.copy(
            configuredWorkers = effectiveWorkers,
            activeWorkers = minOf(status.activeWorkers, effectiveWorkers)
        )
    }

    private fun startMqtt(config: MqttConfig) {
        mqttConfig = config
        if (!config.enabled) {
            MqttStateStore.setState(MqttConnectionState.DISABLED)
            return
        }

        val publisher = MqttPublisher(
            config = config,
            discovery = MqttDiscovery(
                config = config,
                model = Build.MODEL,
                softwareVersion = AppVersion.NAME
            ).messages(),
            telemetryProvider = ::currentTelemetry
        )
        mqttPublisher = publisher
        publisher.start()
    }

    private fun currentTelemetry(): MqttTelemetry? {
        val status = lastStatus ?: MiningStateStore.status.value
        val config = mqttConfig
        return MqttTelemetry.from(
            status = status,
            lifetime = MqttLifetime(
                totalHashes = lifetimeStats.totalHashes,
                sharesSubmitted = lifetimeStats.sharesSubmitted,
                sharesAccepted = lifetimeStats.sharesAccepted,
                sharesRejected = lifetimeStats.sharesRejected,
                blockCandidates = lifetimeStats.blockCandidates,
                bestShareDifficulty = lifetimeStats.bestShareDifficulty
            ),
            deviceId = config.cleanClientId(),
            appVersion = AppVersion.NAME,
            pool = if (status.usingBackup) {
                backupPool.ifBlank { primaryPool }
            } else {
                primaryPool
            }
        )
    }

    private fun persistStats() {
        if (::statsRepository.isInitialized) {
            statsRepository.save(lifetimeStats)
        }
    }

    private fun startForegroundCompat(status: MiningCoordinator.Status) {
        // dataSync is capped at six hours a day from Android 15.
        val type = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            else -> 0
        }
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(status),
            type
        )
    }

    private fun updateNotification(status: MiningCoordinator.Status) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(status))
    }

    private fun buildNotification(
        status: MiningCoordinator.Status
    ): android.app.Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, MiningService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val summary = when (status.connection) {
            MiningCoordinator.ConnectionState.MINING -> {
                "${formatRate(status.hashesPerSecond)} • ${status.activeWorkers} workers"
            }
            MiningCoordinator.ConnectionState.READY -> "Ready"
            MiningCoordinator.ConnectionState.CONNECTING -> "Connecting"
            MiningCoordinator.ConnectionState.SUBSCRIBING -> "Subscribing"
            MiningCoordinator.ConnectionState.AUTHORIZING -> "Authorizing"
            MiningCoordinator.ConnectionState.FAILED -> "Failed"
            MiningCoordinator.ConnectionState.DISCONNECTED -> "Stopped"
        }

        val details = buildString {
            append(summary)
            if (status.backend.contains(GpuMiner.BACKEND_NAME)) {
                append("\nCPU hashrate: ")
                    .append(formatRate(status.cpuHashesPerSecond))
                append("\nGPU hashrate: ")
                    .append(formatRate(status.gpuHashesPerSecond))
            }
            if (status.usingBackup) {
                append("\nPool: backup")
            }
            status.jobId?.let { append("\nJob: ").append(it) }
            status.difficulty?.let { append("\nDifficulty: ").append(it) }
            append("\nBest share difficulty: ")
                .append(
                    formatDifficulty(
                        maxOf(
                            status.bestShareDifficulty,
                            lifetimeStats.bestShareDifficulty
                        )
                    )
                )
            append("\nShares: ")
                .append(status.sharesAccepted)
                .append("/")
                .append(status.sharesSubmitted)
                .append(" accepted, ")
                .append(status.sharesRejected)
                .append(" rejected")
            if (status.blockCandidates > 0) {
                append("\nBlock candidates: ")
                    .append(status.blockCandidates)
                    .append(" (pool confirmation required)")
            }
            status.lastMessage?.let { append("\n").append(it) }
            if (status.paused) {
                append("\nPaused: ").append(status.pauseReason ?: "manual")
                status.pauseUntilMillis?.let { until ->
                    val remaining = (until - System.currentTimeMillis())
                        .coerceAtLeast(0L)
                    append(" (resume in ")
                        .append(formatDuration(remaining))
                        .append(")")
                }
            }
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(
                NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE
            )
            .addAction(0, getString(R.string.stop), stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return
        }
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Mining",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Mining service status"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) {
            return
        }

        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "MinerPhoneR2::Mining"
        ).apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { lock ->
            if (lock.isHeld) {
                lock.release()
            }
        }
        wakeLock = null
    }

    private fun formatDuration(millis: Long): String {
        val totalSeconds = millis / 1_000L
        val hours = totalSeconds / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    }

    private fun formatRate(rate: Double): String = when {
        rate >= 1_000_000_000.0 -> String.format(Locale.US, "%.2f GH/s", rate / 1_000_000_000.0)
        rate >= 1_000_000.0 -> String.format(Locale.US, "%.2f MH/s", rate / 1_000_000.0)
        rate >= 1_000.0 -> String.format(Locale.US, "%.2f kH/s", rate / 1_000.0)
        else -> String.format(Locale.US, "%.2f H/s", rate)
    }

    private fun formatDifficulty(value: Double): String = when {
        !value.isFinite() || value <= 0.0 -> "-"
        value >= 1_000_000.0 ->
            String.format(Locale.US, "%.2fM", value / 1_000_000.0)
        value >= 1_000.0 ->
            String.format(Locale.US, "%.2fk", value / 1_000.0)
        else -> String.format(Locale.US, "%.4f", value)
    }

    companion object {
        fun startIntent(context: Context, settings: MiningSettings): Intent =
            Intent(context, MiningService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_HOST, settings.host)
                .putExtra(EXTRA_PORT, settings.port)
                .putExtra(EXTRA_BACKUP_HOST, settings.backupHost)
                .putExtra(EXTRA_BACKUP_PORT, settings.backupPort)
                .putExtra(EXTRA_USERNAME, settings.username)
                .putExtra(EXTRA_PASSWORD, settings.password)
                .putExtra(EXTRA_BACKUP_PASSWORD, settings.backupPassword)
                .putExtra(EXTRA_WORKERS, settings.workers)
                .putExtra(EXTRA_AUTO_WORKERS, settings.autoWorkers)
                .putExtra(EXTRA_WORKER_PRIORITY_BOOST, settings.workerPriorityBoost)
                .putExtra(EXTRA_USE_GPU, settings.useGpu)
                .putExtra(EXTRA_ARM_ENGINE, settings.armEngine)
                .putExtra(EXTRA_MIN_PAYOUT_PERCENT, settings.minPayoutPercent)

        const val ACTION_START = "com.minerphone.original.action.START"
        const val ACTION_STOP = "com.minerphone.original.action.STOP"
        const val ACTION_PAUSE = "com.minerphone.original.action.PAUSE"
        const val ACTION_RESUME = "com.minerphone.original.action.RESUME"

        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_USERNAME = "username"
        const val EXTRA_MIN_PAYOUT_PERCENT = "minPayoutPercent"
        const val EXTRA_PASSWORD = "password"
        const val EXTRA_BACKUP_HOST = "backupHost"
        const val EXTRA_BACKUP_PORT = "backupPort"
        const val EXTRA_BACKUP_PASSWORD = "backupPassword"
        const val EXTRA_WORKERS = "workers"
        const val EXTRA_AUTO_WORKERS = "autoWorkers"
        const val EXTRA_WORKER_PRIORITY_BOOST = "workerPriorityBoost"
        const val EXTRA_USE_GPU = "useGpu"
        const val EXTRA_ARM_ENGINE = "armEngine"

        const val DEFAULT_PORT = 3333
        const val DEFAULT_MIN_PAYOUT_PERCENT = 98

        private const val CHANNEL_ID = "mining"
        private const val NOTIFICATION_ID = 1001
        private const val STATS_PERSIST_INTERVAL_MS = 10_000L
        private const val SUGGESTED_DIFFICULTY = 0.01
    }
}

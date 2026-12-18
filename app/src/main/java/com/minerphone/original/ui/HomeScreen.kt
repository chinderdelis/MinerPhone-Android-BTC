package com.minerphone.original.ui

import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.minerphone.original.R
import com.minerphone.original.core.mining.MiningCoordinator
import com.minerphone.original.service.MiningStateStore
import com.minerphone.original.thermal.ThermalMonitor
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private data class Vitals(val now: Long, val cpu: Double?, val battery: String)

@Composable
fun HomeScreen(
    modifier: Modifier,
    canStart: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit
) {
    val context = LocalContext.current
    val status by MiningStateStore.status.collectAsState()
    val lifetime by MiningStateStore.stats.collectAsState()
    val history by MiningStateStore.history.collectAsState()
    val monitor = remember { ThermalMonitor(context.applicationContext) }
    val vitals by produceState(Vitals(System.currentTimeMillis(), null, "-")) {
        var sample = monitor.sample()
        var ticks = 0
        while (true) {
            if (ticks++ % 5 == 0) {
                sample = withContext(Dispatchers.IO) { monitor.sample() }
            }
            val intent = context.registerReceiver(
                null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val temperature = sample.batteryTempC?.let {
                String.format(Locale.US, " · %.0f °C", it)
            }.orEmpty()
            value = Vitals(
                System.currentTimeMillis(),
                sample.cpuTempC,
                if (level >= 0) "$level%$temperature" else "-"
            )
            delay(1_000L)
        }
    }
    val running = status.sessionStartedAtMillis != null

    Screen(modifier) {
        Section {
            Text(
                stringResource(stateLabel(status)),
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                formatRate(status.hashesPerSecond),
                style = MaterialTheme.typography.displayMedium
            )
            if (status.gpuHashesPerSecond > 0.0) {
                Text(
                    "CPU ${formatRate(status.cpuHashesPerSecond)} · " +
                        "GPU ${formatRate(status.gpuHashesPerSecond)}"
                )
            }
            Sparkline(history)
            status.pauseUntilMillis?.let {
                Text(
                    stringResource(
                        R.string.resume_in,
                        formatDuration((it - vitals.now).coerceAtLeast(0L))
                    )
                )
            }
        }

        Button(
            onClick = if (running) onStop else onStart,
            enabled = running || canStart,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(if (running) R.string.stop else R.string.start))
        }
        if (running) {
            OutlinedButton(
                onClick = if (status.paused) onResume else onPause,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(if (status.paused) R.string.resume else R.string.pause))
            }
        } else if (!canStart) {
            Text(stringResource(R.string.setup_needed))
        }

        if (status.blockCandidates > 0 || lifetime.blockCandidates > 0) {
            Section { Text(stringResource(R.string.block_candidate)) }
        }

        Section {
            Line(stringResource(R.string.workers), status.activeWorkers.toString())
            Line(
                stringResource(R.string.session),
                status.sessionStartedAtMillis?.let {
                    formatDuration((vitals.now - it).coerceAtLeast(0L))
                } ?: "-"
            )
            Line(
                stringResource(R.string.cpu_temp),
                vitals.cpu?.let { String.format(Locale.US, "%.0f °C", it) } ?: "-"
            )
            Line(stringResource(R.string.battery), vitals.battery)
        }

        Section {
            Line(
                stringResource(R.string.shares),
                "${status.sharesAccepted} / ${status.sharesSubmitted}"
            )
            Line(stringResource(R.string.rejected), status.sharesRejected.toString())
            Line(
                stringResource(R.string.best_difficulty),
                formatCount(
                    maxOf(status.bestShareDifficulty, lifetime.bestShareDifficulty)
                )
            )
            Line(
                stringResource(R.string.lifetime),
                formatCount(lifetime.totalHashes.toDouble())
            )
        }
    }
}

@Composable
private fun Sparkline(samples: List<Float>) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
    ) {
        val top = samples.maxOrNull() ?: 0f
        if (samples.size < 2 || top <= 0f) {
            return@Canvas
        }
        val path = Path()
        samples.forEachIndexed { index, sample ->
            val x = size.width * index / (samples.size - 1)
            val y = size.height * (1f - sample / top)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
    }
}

private fun stateLabel(status: MiningCoordinator.Status): Int = when {
    status.paused -> when (status.pauseReason) {
        "thermal" -> R.string.paused_thermal
        "power" -> R.string.paused_power
        else -> R.string.paused_manual
    }
    status.connection == MiningCoordinator.ConnectionState.MINING -> R.string.state_mining
    status.connection == MiningCoordinator.ConnectionState.FAILED -> R.string.state_failed
    status.sessionStartedAtMillis != null -> R.string.state_connecting
    else -> R.string.state_stopped
}

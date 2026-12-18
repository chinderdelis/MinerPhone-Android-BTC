package com.minerphone.original.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.minerphone.original.R
import com.minerphone.original.core.AppVersion
import com.minerphone.original.core.mining.BackendSelfTest
import com.minerphone.original.mining.CalibrationRunner
import com.minerphone.original.mining.MinerFactory
import com.minerphone.original.mqtt.MqttSettingsCard
import com.minerphone.original.service.MiningStateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    modifier: Modifier,
    form: Form,
    cores: Int,
    onChange: (Form) -> Unit,
    onDim: () -> Unit
) {
    val context = LocalContext.current
    val status by MiningStateStore.status.collectAsState()
    val scope = rememberCoroutineScope()
    var result by rememberSaveable { mutableStateOf("") }
    val running = stringResource(R.string.running)
    // The calibration outlives the composition that started it.
    val currentForm by rememberUpdatedState(form)
    val currentChange by rememberUpdatedState(onChange)

    Screen(modifier) {
        Section(stringResource(R.string.mining)) {
            Field(
                stringResource(R.string.max_workers, cores), form.workers,
                { onChange(form.copy(workers = it)) },
                number = true
            )
            Toggle(stringResource(R.string.auto_workers), form.autoWorkers) {
                onChange(form.copy(autoWorkers = it))
            }
            Toggle(stringResource(R.string.priority_boost), form.priorityBoost) {
                onChange(form.copy(priorityBoost = it))
            }
            Text(stringResource(R.string.arm_engine), style = MaterialTheme.typography.bodyMedium)
            EngineChoice(form.armEngine) { onChange(form.copy(armEngine = it)) }
            Text(
                stringResource(R.string.arm_engine_hint),
                style = MaterialTheme.typography.bodySmall
            )
            Toggle(stringResource(R.string.start_on_boot), form.startOnBoot) {
                onChange(form.copy(startOnBoot = it))
            }
            Toggle(stringResource(R.string.keep_screen_on), form.keepScreenOn) {
                onChange(form.copy(keepScreenOn = it))
            }
            OutlinedButton(onClick = onDim) {
                Text(stringResource(R.string.dim_screen))
            }
        }

        MqttSettingsCard(form, onChange)

        Section(stringResource(R.string.experimental)) {
            Toggle(stringResource(R.string.use_gpu), form.useGpu) {
                onChange(form.copy(useGpu = it))
            }
            Text(
                stringResource(R.string.use_gpu_hint),
                style = MaterialTheme.typography.bodySmall
            )
        }

        Section(stringResource(R.string.diagnostics)) {
            Line(stringResource(R.string.backend), status.backend.ifEmpty { "-" })
            status.workerRates.forEachIndexed { index, rate ->
                Line("#${index + 1}", formatRate(rate))
            }
            Line(stringResource(R.string.last_message), status.lastMessage ?: "-")
            OutlinedButton(onClick = {
                scope.launch {
                    result = running
                    val test = withContext(Dispatchers.Default) {
                        BackendSelfTest(MinerFactory.create()).run()
                    }
                    result = if (test.passed) {
                        context.getString(R.string.self_test_ok, test.backend)
                    } else {
                        context.getString(R.string.self_test_failed, test.detail)
                    }
                }
            }) {
                Text(stringResource(R.string.self_test))
            }
            OutlinedButton(
                enabled = status.sessionStartedAtMillis == null && result != running,
                onClick = {
                    scope.launch {
                        result = running
                        val best = withContext(Dispatchers.Default) {
                            CalibrationRunner.run(cores)
                        }
                        currentChange(currentForm.copy(workers = best.workers.toString()))
                        result = context.getString(
                            R.string.benchmark_result,
                            best.workers,
                            formatRate(best.hashesPerSecond)
                        )
                    }
                }
            ) {
                Text(stringResource(R.string.benchmark))
            }
            if (result.isNotEmpty()) {
                Text(result)
            }
        }

        Text(
            stringResource(R.string.about, AppVersion.DISPLAY_NAME, AppVersion.NAME),
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            stringResource(R.string.passwords_local),
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun EngineChoice(selected: String, onSelect: (String) -> Unit) {
    val options = listOf(
        MinerFactory.ENGINE_AUTO to R.string.arm_engine_auto,
        MinerFactory.ENGINE_TWO_WAY to R.string.arm_engine_two_way,
        MinerFactory.ENGINE_THREE_WAY to R.string.arm_engine_three_way
    )
    Column {
        options.forEach { (value, label) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = selected == value,
                        role = Role.RadioButton,
                        onClick = { onSelect(value) }
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = selected == value, onClick = null)
                Text(stringResource(label))
            }
        }
    }
}

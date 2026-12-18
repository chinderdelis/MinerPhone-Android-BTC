package com.minerphone.original.mqtt

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.minerphone.original.R
import com.minerphone.original.ui.Field
import com.minerphone.original.ui.Form
import com.minerphone.original.ui.Section
import com.minerphone.original.ui.Toggle
import kotlinx.coroutines.launch

@Composable
fun MqttSettingsCard(form: Form, onChange: (Form) -> Unit) {
    val context = LocalContext.current
    val status by MqttStateStore.status.collectAsState()
    val scope = rememberCoroutineScope()
    var testText by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    val mqtt = form.mqtt

    Section(stringResource(R.string.mqtt_title)) {
        Toggle(stringResource(R.string.mqtt_enable), mqtt.enabled) {
            onChange(form.copy(mqtt = mqtt.copy(enabled = it)))
        }
        if (!mqtt.enabled) {
            return@Section
        }
        Text(
            stringResource(R.string.mqtt_warning),
            style = MaterialTheme.typography.bodySmall
        )
        Field(stringResource(R.string.mqtt_broker), mqtt.host, {
            onChange(form.copy(mqtt = mqtt.copy(host = it)))
        })
        Field(
            stringResource(R.string.port), form.mqttPort,
            { onChange(form.copy(mqttPort = it)) },
            number = true
        )
        Field(stringResource(R.string.username), mqtt.username, {
            onChange(form.copy(mqtt = mqtt.copy(username = it)))
        })
        Field(
            stringResource(R.string.password), mqtt.password,
            { onChange(form.copy(mqtt = mqtt.copy(password = it))) },
            secret = true
        )
        Field(stringResource(R.string.mqtt_client), mqtt.clientId, {
            onChange(form.copy(mqtt = mqtt.copy(clientId = it)))
        })
        Field(stringResource(R.string.mqtt_prefix), mqtt.topicPrefix, {
            onChange(form.copy(mqtt = mqtt.copy(topicPrefix = it)))
        })
        Field(
            stringResource(R.string.mqtt_interval), form.mqttInterval,
            { onChange(form.copy(mqttInterval = it)) },
            number = true
        )
        Toggle(stringResource(R.string.mqtt_discovery), mqtt.discoveryEnabled) {
            onChange(form.copy(mqtt = mqtt.copy(discoveryEnabled = it)))
        }
        Text(form.mqttConfig().stateTopic(), style = MaterialTheme.typography.bodySmall)
        Text(
            stringResource(R.string.mqtt_state, status.state.name.lowercase()),
            style = MaterialTheme.typography.bodySmall
        )
        status.lastError?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }
        OutlinedButton(
            enabled = !testing,
            onClick = {
                testing = true
                val config = form.mqttConfig()
                scope.launch {
                    testText = MqttConnectionTester.test(config).fold(
                        onSuccess = {
                            context.getString(R.string.mqtt_ok, config.displayBroker())
                        },
                        onFailure = {
                            context.getString(
                                R.string.mqtt_failed,
                                it.message ?: it::class.simpleName
                            )
                        }
                    )
                    testing = false
                }
            }
        ) {
            Text(stringResource(R.string.mqtt_test))
        }
        if (testText.isNotEmpty()) {
            Text(testText)
        }
    }
}

package com.minerphone.original.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.minerphone.original.R
import com.minerphone.original.service.MiningStateStore

@Composable
fun PoolScreen(
    modifier: Modifier,
    form: Form,
    onChange: (Form) -> Unit,
    scanMessage: Int,
    onScan: () -> Unit
) {
    val status by MiningStateStore.status.collectAsState()
    val required = stringResource(R.string.error_required)
    val badPort = stringResource(R.string.error_port)

    Screen(modifier) {
        Text(
            stringResource(R.string.applies_on_start),
            style = MaterialTheme.typography.bodySmall
        )
        Section(stringResource(R.string.primary_pool)) {
            Field(
                stringResource(R.string.host), form.host,
                { onChange(form.copy(host = it)) },
                error = required.takeIf { form.host.isBlank() }
            )
            Field(
                stringResource(R.string.port), form.port,
                { onChange(form.copy(port = it)) },
                error = badPort.takeIf { !Form.validPort(form.port) },
                number = true
            )
            Field(
                stringResource(R.string.username), form.username,
                { onChange(form.copy(username = it)) },
                error = when {
                    form.username.isBlank() -> required
                    !form.addressValid -> stringResource(R.string.error_address)
                    else -> null
                }
            )
            OutlinedButton(onClick = onScan) {
                Text(stringResource(R.string.scan_qr))
            }
            if (scanMessage != 0) {
                Text(stringResource(scanMessage))
            }
            Field(
                stringResource(R.string.min_payout), form.minPayout,
                { onChange(form.copy(minPayout = it)) },
                hint = stringResource(R.string.min_payout_hint),
                number = true
            )
            Field(
                stringResource(R.string.password), form.password,
                { onChange(form.copy(password = it)) },
                secret = true
            )
        }
        Section(stringResource(R.string.backup_pool)) {
            Field(
                stringResource(R.string.host), form.backupHost,
                { onChange(form.copy(backupHost = it)) }
            )
            Field(
                stringResource(R.string.port), form.backupPort,
                { onChange(form.copy(backupPort = it)) },
                error = badPort.takeIf {
                    form.backupHost.isNotBlank() && !Form.validPort(form.backupPort)
                },
                number = true
            )
            Field(
                stringResource(R.string.password), form.backupPassword,
                { onChange(form.copy(backupPassword = it)) },
                hint = stringResource(R.string.backup_password_hint),
                secret = true
            )
        }
        Section {
            Line(
                stringResource(R.string.pool_in_use),
                stringResource(
                    if (status.usingBackup) R.string.pool_backup else R.string.pool_primary
                )
            )
            Line(stringResource(R.string.job), status.jobId ?: "-")
            Line(stringResource(R.string.difficulty), status.difficulty?.toString() ?: "-")
        }
    }
}

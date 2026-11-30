package dev.grubfx.pbs.android.client.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.grubfx.pbs.android.client.R
import dev.grubfx.pbs.android.client.engine.PbsConnectionConfig

/**
 * Editor for the PBS server configuration.
 *
 * The API token is handled separately from [config]: it is loaded from the encrypted store
 * on demand and never kept in the UI state of the parent screen.
 */
@Composable
fun ServerConfigTab(
    config: PbsConnectionConfig,
    secretToken: String,
    onSaveConfig: (PbsConnectionConfig, String) -> Unit,
    onReloadFromEnv: () -> Unit,
) {
    var repository by remember(config) { mutableStateOf(config.repository) }
    var namespace by remember(config) { mutableStateOf(config.namespace) }
    var backupId by remember(config) { mutableStateOf(config.backupId) }
    val tokenState = remember(secretToken) { TextFieldState(secretToken) }
    var fingerprint by remember(config) { mutableStateOf(config.fingerprint) }
    var showSecret by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("") }
    val keyboardController = LocalSoftwareKeyboardController.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.title_server_config),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )

        OutlinedTextField(
            value = repository,
            onValueChange = { repository = it },
            label = { Text(stringResource(R.string.field_repository)) },
            placeholder = { Text(stringResource(R.string.placeholder_repository)) },
            supportingText = { Text(stringResource(R.string.hint_repository_format)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = namespace,
            onValueChange = { namespace = it },
            label = { Text(stringResource(R.string.field_namespace)) },
            placeholder = { Text(stringResource(R.string.placeholder_namespace)) },
            supportingText = { Text(stringResource(R.string.hint_namespace)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = backupId,
            onValueChange = { backupId = it },
            label = { Text(stringResource(R.string.field_backup_id)) },
            placeholder = { Text(stringResource(R.string.placeholder_backup_id)) },
            supportingText = { Text(stringResource(R.string.hint_backup_id)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedSecureTextField(
            state = tokenState,
            label = { Text(stringResource(R.string.field_secret)) },
            textObfuscationMode = if (showSecret) {
                TextObfuscationMode.Visible
            } else {
                TextObfuscationMode.Hidden
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                TextButton(onClick = { showSecret = !showSecret }) {
                    Text(
                        if (showSecret) {
                            stringResource(R.string.action_hide_secret)
                        } else {
                            stringResource(R.string.action_show_secret)
                        },
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = fingerprint,
            onValueChange = { fingerprint = it },
            label = { Text(stringResource(R.string.field_fingerprint)) },
            placeholder = { Text(stringResource(R.string.placeholder_fingerprint)) },
            supportingText = { Text(stringResource(R.string.hint_fingerprint)) },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = {
                    keyboardController?.hide()
                    onSaveConfig(
                        config.copy(
                            repository = repository.trim(),
                            namespace = namespace.trim(),
                            backupId = backupId.trim().ifBlank { "android-device" },
                            fingerprint = fingerprint.trim(),
                        ),
                        tokenState.text.toString().trim(),
                    )
                    statusMessage = "saved"
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.action_save))
            }

            OutlinedButton(
                onClick = {
                    keyboardController?.hide()
                    onReloadFromEnv()
                    statusMessage = "loaded_env"
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.action_load_env))
            }
        }

        if (statusMessage.isNotBlank()) {
            Text(
                text = stringResource(
                    if (statusMessage == "saved") R.string.status_saved else R.string.status_loaded_env,
                ),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

package dev.grubfx.pbs.android.client.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.core.net.toUri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.grubfx.pbs.android.client.R
import dev.grubfx.pbs.android.client.data.SnapshotParser
import dev.grubfx.pbs.android.client.engine.PbsConnectionConfig
import dev.grubfx.pbs.android.client.ui.UpdateUiState

@Composable
fun BackupDashboardTab(
    hasAllFilesAccess: Boolean,
    config: PbsConnectionConfig,
    topLevelFolders: List<String>,
    isRunning: Boolean,
    logLines: List<String>,
    errorMessage: String?,
    hasNotificationPermission: Boolean,
    updateState: UpdateUiState,
    onCheckUpdates: () -> Unit,
    onInstallUpdate: () -> Unit,
    onDismissUpdate: () -> Unit,
    onRequestStoragePermission: () -> Unit,
    onCheckVersion: () -> Unit,
    onTestConnection: () -> Unit,
    onStartBackup: () -> Unit,
    onStopBackup: () -> Unit,
    onClearLogs: () -> Unit,
    onOpenServerTab: () -> Unit,
) {
    val listState = rememberLazyListState()
    val context = LocalContext.current

    LaunchedEffect(logLines.size) {
        if (logLines.isNotEmpty()) {
            listState.animateScrollToItem(logLines.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val availableRelease = updateState.availableRelease
        if (availableRelease != null && !updateState.dismissed) {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val sizeSuffix = availableRelease.apkSizeBytes
                        ?.let { " (${SnapshotParser.formatBytes(it)})" }
                        .orEmpty()
                    Text(
                        text = stringResource(R.string.update_available_title, availableRelease.version) + sizeSuffix,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    if (updateState.isDownloading) {
                        if (updateState.downloadProgress >= 0f) {
                            LinearProgressIndicator(
                                progress = { updateState.downloadProgress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = stringResource(
                                    R.string.update_downloading,
                                    (updateState.downloadProgress * 100).toInt().coerceIn(0, 100),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = stringResource(R.string.update_downloading_indeterminate),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }

                    if (updateState.needsInstallPermissionHint) {
                        Text(
                            text = stringResource(R.string.update_permission_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    updateState.errorMessage?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (availableRelease.apkDownloadUrl != null) {
                            Button(
                                onClick = onInstallUpdate,
                                enabled = !updateState.isDownloading,
                            ) {
                                Text(stringResource(R.string.action_install_update))
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, availableRelease.htmlUrl.toUri())
                                context.startActivity(intent)
                            },
                        ) {
                            Text(stringResource(R.string.action_open_github))
                        }
                        if (!updateState.isDownloading) {
                            TextButton(onClick = onDismissUpdate) {
                                Text(stringResource(R.string.action_dismiss_update))
                            }
                        }
                    }
                }
            }
        }

        // Permission & Target Summary Card
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (hasAllFilesAccess) {
                            stringResource(R.string.status_storage_access_ok)
                        } else {
                            stringResource(R.string.status_storage_access_missing)
                        },
                        color = if (hasAllFilesAccess) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        fontWeight = FontWeight.Bold,
                    )
                    if (!hasAllFilesAccess) {
                        Button(onClick = onRequestStoragePermission) {
                            Text(stringResource(R.string.action_grant))
                        }
                    }
                }

                HorizontalDivider()

                Text(
                    text = stringResource(
                        R.string.label_repository_value,
                        config.repository.ifBlank { stringResource(R.string.value_not_set) },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = stringResource(
                        R.string.label_namespace_backup_id,
                        config.namespace.ifBlank { stringResource(R.string.value_root) },
                        config.backupId,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                val activeExcludedCount = topLevelFolders.count { it in config.userExcludedFolders }
                val activeCount = topLevelFolders.size - activeExcludedCount
                Text(
                    text = pluralStringResource(
                        R.plurals.label_active_folders,
                        activeCount,
                        activeCount,
                        topLevelFolders.size,
                        activeExcludedCount,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )

                if (config.repository.isBlank()) {
                    TextButton(onClick = onOpenServerTab) {
                        Text(stringResource(R.string.action_configure_server))
                    }
                }

                errorMessage?.let { message ->
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (!hasNotificationPermission) {
                    Text(
                        text = stringResource(R.string.hint_notifications_disabled),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onCheckUpdates,
                        enabled = !updateState.isChecking && !updateState.isDownloading,
                    ) {
                        Text(stringResource(R.string.action_check_updates))
                    }
                    when {
                        updateState.isChecking -> {
                            Text(
                                text = stringResource(R.string.update_checking),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        updateState.statusMessage != null -> {
                            Text(
                                text = updateState.statusMessage,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // Action Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onCheckVersion,
                enabled = !isRunning,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.action_binary_version))
            }
            OutlinedButton(
                onClick = onTestConnection,
                enabled = !isRunning,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.action_test_snapshots))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isRunning) {
                Button(
                    onClick = onStopBackup,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.action_stop_backup))
                }
            } else {
                Button(
                    onClick = onStartBackup,
                    enabled = hasAllFilesAccess,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.action_start_backup))
                }
            }
            if (logLines.isNotEmpty() && !isRunning) {
                val logCopiedMessage = stringResource(R.string.status_log_copied)
                TextButton(
                    onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText("PBS Backup Log", logLines.joinToString("\n")),
                        )
                        Toast.makeText(
                            context,
                            logCopiedMessage,
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                ) {
                    Text(stringResource(R.string.action_copy_log))
                }
                TextButton(onClick = onClearLogs) {
                    Text(stringResource(R.string.action_clear_log))
                }
            }
        }

        if (isRunning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        // Live Terminal Output
        Text(
            text = stringResource(R.string.label_live_output),
            style = MaterialTheme.typography.labelMedium,
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color(0xFF1E1E1E), RoundedCornerShape(8.dp))
                .padding(10.dp),
        ) {
            if (logLines.isEmpty()) {
                Text(
                    text = stringResource(R.string.log_idle_hint),
                    color = Color(0xFF888888),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(logLines) { line ->
                        Text(
                            text = line,
                            color = when {
                                line.startsWith("Error") || line.contains("Error:") -> Color(0xFFFF6B6B)
                                line.startsWith("==>") || line.startsWith("$") -> Color(0xFF69DB7C)
                                else -> Color(0xFFE0E0E0)
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

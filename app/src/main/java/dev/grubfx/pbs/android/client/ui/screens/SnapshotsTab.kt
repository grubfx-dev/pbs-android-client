package dev.grubfx.pbs.android.client.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.grubfx.pbs.android.client.R
import dev.grubfx.pbs.android.client.data.PbsSnapshot
import dev.grubfx.pbs.android.client.data.SnapshotParser
import dev.grubfx.pbs.android.client.data.SnapshotVerifyState
import dev.grubfx.pbs.android.client.engine.PbsConnectionConfig
import dev.grubfx.pbs.android.client.ui.SnapshotsUiState
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SnapshotsTab(
    config: PbsConnectionConfig,
    state: SnapshotsUiState,
    onRefresh: () -> Unit,
    onOpenServerTab: () -> Unit,
) {
    var onlyCurrentDevice by rememberSaveable { mutableStateOf(false) }

    val distinctBackupIds = remember(state.snapshots) {
        state.snapshots.map { it.backupId }.distinct()
    }
    val hasMultipleDevices = distinctBackupIds.size > 1
    val visibleSnapshots = remember(state.snapshots, onlyCurrentDevice, config.backupId, hasMultipleDevices) {
        if (onlyCurrentDevice && hasMultipleDevices && config.backupId.isNotBlank()) {
            state.snapshots.filter { it.backupId == config.backupId }
        } else {
            state.snapshots
        }
    }
    val totalSizeBytes = remember(visibleSnapshots) {
        val knownSizes = visibleSnapshots.mapNotNull { it.sizeBytes }
        if (knownSizes.isEmpty()) null else knownSizes.sum()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.title_snapshots),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                val namespaceLabel = config.namespace.ifBlank { stringResource(R.string.value_root) }
                val summary = if (state.hasLoaded && state.error == null) {
                    val countText = pluralStringResource(
                        R.plurals.snapshots_count,
                        visibleSnapshots.size,
                        visibleSnapshots.size,
                    )
                    if (totalSizeBytes != null) {
                        "$countText • ${SnapshotParser.formatBytes(totalSizeBytes)} • ns: $namespaceLabel"
                    } else {
                        "$countText • ns: $namespaceLabel"
                    }
                } else {
                    "ns: $namespaceLabel"
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = onRefresh,
                enabled = !state.isLoading && config.repository.isNotBlank(),
            ) {
                Text(stringResource(R.string.action_refresh))
            }
        }

        if (hasMultipleDevices && config.backupId.isNotBlank()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !onlyCurrentDevice,
                    onClick = { onlyCurrentDevice = false },
                    label = { Text(stringResource(R.string.filter_snapshots_all, state.snapshots.size)) },
                )
                FilterChip(
                    selected = onlyCurrentDevice,
                    onClick = { onlyCurrentDevice = true },
                    label = { Text(stringResource(R.string.filter_snapshots_device, config.backupId)) },
                )
            }
        }

        if (config.repository.isBlank()) {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.error_repository_empty),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = onOpenServerTab) {
                        Text(stringResource(R.string.action_configure_server))
                    }
                }
            }
        } else {
            PullToRefreshBox(
                isRefreshing = state.isLoading,
                onRefresh = onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                when {
                    state.error != null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                        ) {
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.error_snapshots_load_failed),
                                        color = MaterialTheme.colorScheme.error,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = state.error,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    state.hasLoaded && visibleSnapshots.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.empty_snapshots),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    else -> {
                        val dateFormatter = remember {
                            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(
                                items = visibleSnapshots,
                                key = { it.stableKey },
                            ) { snapshot ->
                                SnapshotCard(
                                    snapshot = snapshot,
                                    formattedTime = dateFormatter.format(Date(snapshot.backupTimeSeconds * 1000L)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SnapshotCard(
    snapshot: PbsSnapshot,
    formattedTime: String,
) {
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
                    text = snapshot.group,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                snapshot.sizeBytes?.let { bytes ->
                    Text(
                        text = SnapshotParser.formatBytes(bytes),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Text(
                text = formattedTime,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when (snapshot.verifyState) {
                    SnapshotVerifyState.OK -> StatusBadge(
                        text = stringResource(R.string.badge_verified_ok),
                        containerColor = Color(0xFF153824),
                        contentColor = Color(0xFF69DB7C),
                    )

                    SnapshotVerifyState.FAILED -> StatusBadge(
                        text = stringResource(R.string.badge_verified_failed),
                        containerColor = Color(0xFF3E1818),
                        contentColor = Color(0xFFFF6B6B),
                    )

                    SnapshotVerifyState.NONE -> StatusBadge(
                        text = stringResource(R.string.badge_unverified),
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (snapshot.isProtected) {
                    StatusBadge(
                        text = stringResource(R.string.badge_protected),
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }

                if (snapshot.isEncrypted) {
                    StatusBadge(
                        text = stringResource(R.string.badge_encrypted),
                        containerColor = Color(0xFF132D3F),
                        contentColor = Color(0xFF74C0FC),
                    )
                }
            }

            if (snapshot.files.isNotEmpty()) {
                Text(
                    text = snapshot.files.joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            snapshot.comment?.let { comment ->
                Text(
                    text = comment,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun StatusBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

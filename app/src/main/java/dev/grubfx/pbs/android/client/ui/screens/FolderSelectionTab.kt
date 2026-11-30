package dev.grubfx.pbs.android.client.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.grubfx.pbs.android.client.R
import dev.grubfx.pbs.android.client.data.ExcludeGenerator

@Composable
fun FolderSelectionTab(
    hasAllFilesAccess: Boolean,
    topLevelFolders: List<String>,
    excludedFolders: Set<String>,
    onRequestStoragePermission: () -> Unit,
    onRefreshFolders: () -> Unit,
    onUpdateExcludedFolders: (Set<String>) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.title_folders),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = stringResource(R.string.hint_folders),
            style = MaterialTheme.typography.bodySmall,
        )

        if (!hasAllFilesAccess) {
            Button(onClick = onRequestStoragePermission) {
                Text(stringResource(R.string.action_grant_scan))
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onUpdateExcludedFolders(emptySet()) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.action_select_all))
                }
                OutlinedButton(
                    onClick = { onUpdateExcludedFolders(topLevelFolders.toSet()) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.action_deselect_all))
                }
                TextButton(onClick = onRefreshFolders) {
                    Text(stringResource(R.string.action_refresh))
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                items(topLevelFolders) { folder ->
                    val isIncluded = !excludedFolders.contains(folder)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = excludedFolders.toMutableSet()
                                if (isIncluded) next.add(folder) else next.remove(folder)
                                onUpdateExcludedFolders(next)
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = isIncluded,
                            onCheckedChange = { checked ->
                                val next = excludedFolders.toMutableSet()
                                if (!checked) next.add(folder) else next.remove(folder)
                                onUpdateExcludedFolders(next)
                            },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "/storage/emulated/0/$folder",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    HorizontalDivider()
                }
            }

            Text(
                text = stringResource(
                    R.string.label_mandatory_excludes,
                    ExcludeGenerator.MANDATORY_EXCLUDES.joinToString(", "),
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

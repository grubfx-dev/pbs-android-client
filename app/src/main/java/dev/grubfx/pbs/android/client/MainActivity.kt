package dev.grubfx.pbs.android.client

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.grubfx.pbs.android.client.data.ExcludeGenerator
import dev.grubfx.pbs.android.client.data.LanguageSwitcher
import dev.grubfx.pbs.android.client.engine.PbsRunnerConfig
import dev.grubfx.pbs.android.client.ui.BackupViewModel

class MainActivity : ComponentActivity() {

    private val hasAllFilesAccessState = mutableStateOf(value = false)
    private val topLevelFoldersState = mutableStateOf<List<String>>(emptyList())
    private val viewModel: BackupViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    PbsClientApp(
                        hasAllFilesAccess = hasAllFilesAccessState.value,
                        topLevelFolders = topLevelFoldersState.value,
                        viewModel = viewModel,
                        onRequestStoragePermission = { requestStoragePermission() },
                        onRefreshFolders = { refreshStorageFolders() },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updatePermissionState()
        refreshStorageFolders()
    }

    private fun updatePermissionState() {
        hasAllFilesAccessState.value =
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) || Environment.isExternalStorageManager()
    }

    private fun refreshStorageFolders() {
        if ((Build.VERSION.SDK_INT < Build.VERSION_CODES.R) || Environment.isExternalStorageManager()) {
            topLevelFoldersState.value =
                ExcludeGenerator.getTopLevelDirectories(Environment.getExternalStorageDirectory())
        }
    }

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PbsClientApp(
    hasAllFilesAccess: Boolean,
    topLevelFolders: List<String>,
    viewModel: BackupViewModel,
    onRequestStoragePermission: () -> Unit,
    onRefreshFolders: () -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val config by viewModel.config.collectAsStateWithLifecycle()
    val isRunning by viewModel.isRunning.collectAsStateWithLifecycle()
    val logLines by viewModel.logLines.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(stringResource(R.string.app_title))
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        LanguageMenu()
                    },
                )
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text(stringResource(R.string.tab_backup_log)) },
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text(stringResource(R.string.tab_server_token)) },
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = {
                            onRefreshFolders()
                            selectedTab = 2
                        },
                        text = { Text(stringResource(R.string.tab_folders, topLevelFolders.size)) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (selectedTab) {
                0 -> BackupDashboardTab(
                    hasAllFilesAccess = hasAllFilesAccess,
                    config = config,
                    topLevelFolders = topLevelFolders,
                    isRunning = isRunning,
                    logLines = logLines,
                    onRequestStoragePermission = onRequestStoragePermission,
                    onCheckVersion = viewModel::checkVersion,
                    onTestConnection = viewModel::testConnection,
                    onStartBackup = viewModel::startBackup,
                    onClearLogs = viewModel::clearLog,
                    onOpenServerTab = { selectedTab = 1 },
                )

                1 -> ServerConfigTab(
                    config = config,
                    onSaveConfig = viewModel::updateConfig,
                    onReloadFromEnv = viewModel::reloadConfigFromEnv,
                )

                2 -> FolderSelectionTab(
                    hasAllFilesAccess = hasAllFilesAccess,
                    topLevelFolders = topLevelFolders,
                    excludedFolders = config.userExcludedFolders,
                    onRequestStoragePermission = onRequestStoragePermission,
                    onRefreshFolders = onRefreshFolders,
                    onUpdateExcludedFolders = { newExcluded ->
                        viewModel.updateConfig(config.copy(userExcludedFolders = newExcluded))
                    },
                )
            }
        }
    }
}

/**
 * Language picker backed by the platform locale manager. The selection is stored by the system
 * and therefore also shows up in *System settings → Apps → Languages*.
 */
@Composable
private fun LanguageMenu() {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val currentTag = remember { LanguageSwitcher.currentTag(context) }

    TextButton(onClick = { expanded = true }) {
        Text(
            text = when (currentTag) {
                LanguageSwitcher.TAG_GERMAN -> "DE"
                else -> "EN"
            },
            fontWeight = FontWeight.Bold,
        )
    }

    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        LanguageSwitcher.supportedTags.forEach { tag ->
            DropdownMenuItem(
                text = {
                    Text(
                        text = when (tag) {
                            LanguageSwitcher.TAG_GERMAN -> stringResource(R.string.language_german)
                            else -> stringResource(R.string.language_english)
                        },
                        fontWeight = if (tag == currentTag) FontWeight.Bold else FontWeight.Normal,
                    )
                },
                onClick = {
                    LanguageSwitcher.apply(context, tag)
                    expanded = false
                },
            )
        }
    }
}

@Composable
fun BackupDashboardTab(
    hasAllFilesAccess: Boolean,
    config: PbsRunnerConfig,
    topLevelFolders: List<String>,
    isRunning: Boolean,
    logLines: List<String>,
    onRequestStoragePermission: () -> Unit,
    onCheckVersion: () -> Unit,
    onTestConnection: () -> Unit,
    onStartBackup: () -> Unit,
    onClearLogs: () -> Unit,
    onOpenServerTab: () -> Unit,
) {
    val listState = rememberLazyListState()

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
                val activeCount = (topLevelFolders.size - config.userExcludedFolders.size).coerceAtLeast(0)
                Text(
                    text = pluralStringResource(
                        R.plurals.label_active_folders,
                        activeCount,
                        activeCount,
                        topLevelFolders.size,
                        config.userExcludedFolders.size,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )

                if (config.repository.isBlank()) {
                    TextButton(onClick = onOpenServerTab) {
                        Text(stringResource(R.string.action_configure_server))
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
            Button(
                onClick = onStartBackup,
                enabled = !isRunning && hasAllFilesAccess,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    if (isRunning) {
                        stringResource(R.string.action_backup_running)
                    } else {
                        stringResource(R.string.action_start_backup)
                    },
                )
            }
            if (logLines.isNotEmpty() && !isRunning) {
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

@Composable
fun ServerConfigTab(
    config: PbsRunnerConfig,
    onSaveConfig: (PbsRunnerConfig) -> Unit,
    onReloadFromEnv: () -> Unit,
) {
    var repository by remember(config) { mutableStateOf(config.repository) }
    var namespace by remember(config) { mutableStateOf(config.namespace) }
    var backupId by remember(config) { mutableStateOf(config.backupId) }
    var secretToken by remember(config) { mutableStateOf(config.secretToken) }
    var fingerprint by remember(config) { mutableStateOf(config.fingerprint) }
    var showSecret by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("") }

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

        OutlinedTextField(
            value = secretToken,
            onValueChange = { secretToken = it },
            label = { Text(stringResource(R.string.field_secret)) },
            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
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
            singleLine = true,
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
                    onSaveConfig(
                        config.copy(
                            repository = repository.trim(),
                            namespace = namespace.trim(),
                            backupId = backupId.trim().ifBlank { "android-device" },
                            secretToken = secretToken.trim(),
                            fingerprint = fingerprint.trim(),
                        )
                    )
                    statusMessage = "saved"
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.action_save))
            }

            OutlinedButton(
                onClick = {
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

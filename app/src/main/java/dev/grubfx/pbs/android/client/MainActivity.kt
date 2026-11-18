package dev.grubfx.pbs.android.client

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.grubfx.pbs.android.client.data.ExcludeGenerator
import dev.grubfx.pbs.android.client.data.PbsConfigRepository
import dev.grubfx.pbs.android.client.engine.PbsProcessRunner
import dev.grubfx.pbs.android.client.engine.PbsRunnerConfig
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val hasAllFilesAccessState = mutableStateOf(value = false)
    private val topLevelFoldersState = mutableStateOf<List<String>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val configRepo = PbsConfigRepository(this)
        val runner = PbsProcessRunner(this)

        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    PbsClientApp(
                        hasAllFilesAccess = hasAllFilesAccessState.value,
                        topLevelFolders = topLevelFoldersState.value,
                        configRepo = configRepo,
                        runner = runner,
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
    configRepo: PbsConfigRepository,
    runner: PbsProcessRunner,
    onRequestStoragePermission: () -> Unit,
    onRefreshFolders: () -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var config by remember { mutableStateOf(configRepo.loadConfig()) }
    var isRunning by remember { mutableStateOf(false) }
    val logLines = remember { mutableStateListOf<String>() }
    val coroutineScope = rememberCoroutineScope()

    val updateConfig: (PbsRunnerConfig) -> Unit = { newConfig ->
        config = newConfig
        configRepo.saveConfig(newConfig)
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text("Proxmox Backup Client")
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                )
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Backup & Log") },
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Server & Token") },
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = {
                            onRefreshFolders()
                            selectedTab = 2
                        },
                        text = { Text("Ordner (${topLevelFolders.size})") },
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
                    onCheckVersion = {
                        val ver = runner.checkVersion()
                        logLines.add("==> Native Binary Version:")
                        logLines.add(ver)
                    },
                    onTestConnection = {
                        if (!isRunning) {
                            isRunning = true
                            logLines.clear()
                            coroutineScope.launch {
                                runner.testConnection(config).collect { line ->
                                    logLines.add(line)
                                }
                                isRunning = false
                            }
                        }
                    },
                    onStartBackup = {
                        if (!isRunning) {
                            isRunning = true
                            logLines.clear()
                            coroutineScope.launch {
                                runner.runBackup(config).collect { line ->
                                    logLines.add(line)
                                }
                                isRunning = false
                            }
                        }
                    },
                    onClearLogs = { logLines.clear() },
                    onOpenServerTab = { selectedTab = 1 },
                )

                1 -> ServerConfigTab(
                    config = config,
                    onSaveConfig = updateConfig,
                    onReloadFromEnv = {
                        config = configRepo.resetToEnvDefaults()
                    },
                )

                2 -> FolderSelectionTab(
                    hasAllFilesAccess = hasAllFilesAccess,
                    topLevelFolders = topLevelFolders,
                    excludedFolders = config.userExcludedFolders,
                    onRequestStoragePermission = onRequestStoragePermission,
                    onRefreshFolders = onRefreshFolders,
                    onUpdateExcludedFolders = { newExcluded ->
                        updateConfig(config.copy(userExcludedFolders = newExcluded))
                    },
                )
            }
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
                        text = if (hasAllFilesAccess) "✓ All Files Access aktiv" else "⚠ Dateizugriff fehlt",
                        color = if (hasAllFilesAccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )
                    if (!hasAllFilesAccess) {
                        Button(onClick = onRequestStoragePermission) {
                            Text("Freigeben")
                        }
                    }
                }

                HorizontalDivider()

                Text(
                    text = "Repository: ${config.repository.ifBlank { "(nicht gesetzt)" }}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "Namespace: ${config.namespace.ifBlank { "(root)" }} | Backup-ID: ${config.backupId}",
                    style = MaterialTheme.typography.bodySmall,
                )
                val activeCount = (topLevelFolders.size - config.userExcludedFolders.size).coerceAtLeast(0)
                Text(
                    text = "Aktive Ordner: $activeCount von ${topLevelFolders.size} (${config.userExcludedFolders.size} abgewählt)",
                    style = MaterialTheme.typography.bodySmall,
                )

                if (config.repository.isBlank()) {
                    TextButton(onClick = onOpenServerTab) {
                        Text("→ Jetzt PBS Server & Token konfigurieren")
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
                Text("Binary Version")
            }
            OutlinedButton(
                onClick = onTestConnection,
                enabled = !isRunning,
                modifier = Modifier.weight(1f),
            ) {
                Text("Test (Snapshots)")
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
                Text(if (isRunning) "Läuft..." else "Backup jetzt starten")
            }
            if (logLines.isNotEmpty() && !isRunning) {
                TextButton(onClick = onClearLogs) {
                    Text("Log leeren")
                }
            }
        }

        if (isRunning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        // Live Terminal Output
        Text(
            text = "Live CLI Output (libpbsclient.so):",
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
                    text = "Bereit. Klicke auf 'Binary Version', 'Test (Snapshots)' oder 'Backup jetzt starten'.",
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
            text = "PBS Server & API-Token",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )

        OutlinedTextField(
            value = repository,
            onValueChange = { repository = it },
            label = { Text("PBS Repository") },
            placeholder = { Text("user@pbs!token@100.x.y.z:datastore") },
            supportingText = { Text("Format: user@realm!token@tailscale-ip:datastore") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = namespace,
            onValueChange = { namespace = it },
            label = { Text("Namespace (--ns)") },
            placeholder = { Text("z. B. android-test") },
            supportingText = { Text("Isolierter Namespace auf dem Datastore") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = backupId,
            onValueChange = { backupId = it },
            label = { Text("Backup-ID (--backup-id)") },
            placeholder = { Text("android-device") },
            supportingText = { Text("Name des Geräts im PBS Snapshot (host/<backup-id>)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = secretToken,
            onValueChange = { secretToken = it },
            label = { Text("API Token Secret / Passwort (PBS_PASSWORD)") },
            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                TextButton(onClick = { showSecret = !showSecret }) {
                    Text(if (showSecret) "Verbergen" else "Zeigen")
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = fingerprint,
            onValueChange = { fingerprint = it },
            label = { Text("TLS Fingerprint (PBS_FINGERPRINT)") },
            placeholder = { Text("aa:bb:cc:dd:...") },
            supportingText = { Text("SHA-256 Fingerprint des PBS-Servers (bei selbstsigniertem Zertifikat)") },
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
                    statusMessage = "✓ Gespeichert (EncryptedSharedPreferences)"
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("Speichern")
            }

            OutlinedButton(
                onClick = {
                    onReloadFromEnv()
                    statusMessage = "✓ Werte aus .env (BuildConfig) geladen"
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("Aus .env laden")
            }
        }

        if (statusMessage.isNotBlank()) {
            Text(
                text = statusMessage,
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
            text = "Ordner in /storage/emulated/0",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Angehakte Ordner werden gesichert. Abgewählte Ordner werden per --exclude übersprungen.",
            style = MaterialTheme.typography.bodySmall,
        )

        if (!hasAllFilesAccess) {
            Button(onClick = onRequestStoragePermission) {
                Text("All Files Access freigeben, um Ordner zu scannen")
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
                    Text("Alle auswählen")
                }
                OutlinedButton(
                    onClick = { onUpdateExcludedFolders(topLevelFolders.toSet()) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Alle abwählen")
                }
                TextButton(onClick = onRefreshFolders) {
                    Text("↻")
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
                text = "Automatisch immer ausgeschlossen: ${ExcludeGenerator.MANDATORY_EXCLUDES.joinToString(", ")}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

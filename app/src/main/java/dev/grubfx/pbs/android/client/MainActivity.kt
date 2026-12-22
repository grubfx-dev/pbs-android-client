package dev.grubfx.pbs.android.client

import android.Manifest
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.grubfx.pbs.android.client.data.ExcludeGenerator
import dev.grubfx.pbs.android.client.ui.BackupViewModel
import dev.grubfx.pbs.android.client.ui.components.LanguageMenu
import dev.grubfx.pbs.android.client.ui.screens.BackupDashboardTab
import dev.grubfx.pbs.android.client.ui.screens.FolderSelectionTab
import dev.grubfx.pbs.android.client.ui.screens.ServerConfigTab
import dev.grubfx.pbs.android.client.ui.screens.SnapshotsTab
import dev.grubfx.pbs.android.client.ui.theme.LocalIsDebugBuild
import dev.grubfx.pbs.android.client.ui.theme.PbsTheme

class MainActivity : ComponentActivity() {

    private val viewModel: BackupViewModel by viewModels()

    /** Ensures the notification permission dialog is only shown once per app session. */
    private var notificationPermissionRequested = false

    private val requestNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.updateNotificationPermission(granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        checkNotificationPermission()

        val isDebugBuild = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

        setContent {
            CompositionLocalProvider(LocalIsDebugBuild provides isDebugBuild) {
                PbsTheme {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        PbsClientApp(
                            viewModel = viewModel,
                            onRequestStoragePermission = { requestStoragePermission() },
                            onRefreshFolders = { refreshStorageFolders() },
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updatePermissionState()
        refreshStorageFolders()
    }

    private fun checkNotificationPermission() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.updateNotificationPermission(granted)
        if (!granted && !notificationPermissionRequested) {
            // Only ask once, a permanently denied permission cannot be requested again and
            // the user is informed through the dashboard hint instead.
            notificationPermissionRequested = true
            requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun updatePermissionState() {
        val hasAccess = Environment.isExternalStorageManager()
        viewModel.updatePermissionState(hasAccess)
    }

    private fun refreshStorageFolders() {
        if (Environment.isExternalStorageManager()) {
            val folders = ExcludeGenerator.getTopLevelDirectories(Environment.getExternalStorageDirectory())
            viewModel.updateTopLevelFolders(folders)
        }
    }

    private fun requestStoragePermission() {
        if (!Environment.isExternalStorageManager()) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = "package:$packageName".toUri()
            }
            startActivity(intent)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PbsClientApp(
    viewModel: BackupViewModel,
    onRequestStoragePermission: () -> Unit,
    onRefreshFolders: () -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val config by viewModel.config.collectAsStateWithLifecycle()
    val isRunning by viewModel.isRunning.collectAsStateWithLifecycle()
    val logLines by viewModel.logLines.collectAsStateWithLifecycle()
    val hasAllFilesAccess by viewModel.hasAllFilesAccess.collectAsStateWithLifecycle()
    val topLevelFolders by viewModel.topLevelFolders.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val secretToken by viewModel.secretToken.collectAsStateWithLifecycle()
    val hasNotificationPermission by viewModel.hasNotificationPermission.collectAsStateWithLifecycle()
    val snapshotsState by viewModel.snapshotsState.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(updateState.statusMessage) {
        val msg = updateState.statusMessage ?: return@LaunchedEffect
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        viewModel.consumeUpdateStatusMessage()
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab == 1) {
            viewModel.refreshSnapshots(force = false)
        }
        if (selectedTab == 2) {
            viewModel.loadSecretTokenForEditing()
        } else {
            viewModel.clearSecretToken()
        }
    }

    Scaffold(
        topBar = {
            val isDebugBuild = LocalIsDebugBuild.current
            Column {
                if (isDebugBuild) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFB91C1C))
                            .statusBarsPadding()
                            .padding(vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.banner_debug_build),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                    }
                }
                TopAppBar(
                    windowInsets = if (isDebugBuild) {
                        TopAppBarDefaults.windowInsets.only(WindowInsetsSides.Horizontal)
                    } else {
                        TopAppBarDefaults.windowInsets
                    },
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
                        IconButton(
                            onClick = viewModel::checkForUpdateManually,
                            enabled = !updateState.isChecking && !updateState.isDownloading,
                        ) {
                            if (updateState.isChecking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    painter = painterResource(R.drawable.ic_update_check),
                                    contentDescription = stringResource(R.string.action_check_updates),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        LanguageMenu()
                    },
                )
                PrimaryTabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = {
                            Text(
                                text = stringResource(R.string.tab_backup_log),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = {
                            Text(
                                text = stringResource(R.string.tab_snapshots),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = {
                            Text(
                                text = stringResource(R.string.tab_server_token),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    Tab(
                        selected = selectedTab == 3,
                        onClick = {
                            onRefreshFolders()
                            selectedTab = 3
                        },
                        text = {
                            Text(
                                text = stringResource(R.string.tab_folders, topLevelFolders.size),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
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
                    errorMessage = errorMessage,
                    hasNotificationPermission = hasNotificationPermission,
                    updateState = updateState,
                    onInstallUpdate = viewModel::installAvailableUpdate,
                    onDismissUpdate = viewModel::dismissUpdateBanner,
                    onRequestStoragePermission = onRequestStoragePermission,
                    onCheckVersion = viewModel::checkVersion,
                    onTestConnection = viewModel::testConnection,
                    onStartBackup = viewModel::startBackup,
                    onStopBackup = viewModel::stopBackup,
                    onClearLogs = viewModel::clearLog,
                    onOpenServerTab = { selectedTab = 2 },
                )

                1 -> SnapshotsTab(
                    config = config,
                    state = snapshotsState,
                    onRefresh = { viewModel.refreshSnapshots(force = true) },
                    onOpenServerTab = { selectedTab = 2 },
                )

                2 -> ServerConfigTab(
                    config = config,
                    secretToken = secretToken,
                    onSaveConfig = viewModel::updateConfig,
                    onReloadFromEnv = viewModel::reloadConfigFromEnv,
                )

                3 -> FolderSelectionTab(
                    hasAllFilesAccess = hasAllFilesAccess,
                    topLevelFolders = topLevelFolders,
                    excludedFolders = config.userExcludedFolders,
                    onRequestStoragePermission = onRequestStoragePermission,
                    onRefreshFolders = onRefreshFolders,
                    onUpdateExcludedFolders = viewModel::updateExcludedFolders,
                )
            }
        }
    }
}

package dev.grubfx.pbs.android.client.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.grubfx.pbs.android.client.BuildConfig
import dev.grubfx.pbs.android.client.R
import dev.grubfx.pbs.android.client.data.AppRelease
import dev.grubfx.pbs.android.client.data.AppUpdater
import dev.grubfx.pbs.android.client.data.InstallLaunchResult
import dev.grubfx.pbs.android.client.data.PbsConfigRepository
import dev.grubfx.pbs.android.client.data.PbsSnapshot
import dev.grubfx.pbs.android.client.engine.BackupForegroundWorker
import dev.grubfx.pbs.android.client.engine.BackupLogBus
import dev.grubfx.pbs.android.client.engine.PbsConnectionConfig
import dev.grubfx.pbs.android.client.engine.PbsProcessRunner
import dev.grubfx.pbs.android.client.engine.PbsRunnerConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SnapshotsUiState(
    val snapshots: List<PbsSnapshot> = emptyList(),
    val isLoading: Boolean = false,
    val hasLoaded: Boolean = false,
    val error: String? = null,
)

data class UpdateUiState(
    val availableRelease: AppRelease? = null,
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val needsInstallPermissionHint: Boolean = false,
    val dismissed: Boolean = false,
)

/**
 * Holds the configuration, permissions, folder scan state, and terminal output of backups.
 *
 * Persisted through activity recreation (e.g. locale changes or rotation).
 *
 * The exposed configuration is the secret-free [PbsConnectionConfig]; the API token is only
 * read inside the engine layer and never enters the UI state.
 */
class BackupViewModel(application: Application) : AndroidViewModel(application) {

    private val configRepo = PbsConfigRepository(application)
    private val runner = PbsProcessRunner(application)
    private val workManager = WorkManager.getInstance(application)

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    /**
     * The API token is only populated while the server configuration tab is open, so the
     * credential does not sit in the UI state for the whole lifetime of the screen.
     */
    private val _secretToken = MutableStateFlow("")
    val secretToken: StateFlow<String> = _secretToken.asStateFlow()

    private val _config = MutableStateFlow(loadConfigSafely())
    val config: StateFlow<PbsConnectionConfig> = _config.asStateFlow()

    private val _logLines = MutableStateFlow<List<String>>(emptyList())
    val logLines: StateFlow<List<String>> = _logLines.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _hasAllFilesAccess = MutableStateFlow(false)
    val hasAllFilesAccess: StateFlow<Boolean> = _hasAllFilesAccess.asStateFlow()

    /** False when the user did not grant the notification permission. */
    private val _hasNotificationPermission = MutableStateFlow(true)
    val hasNotificationPermission: StateFlow<Boolean> = _hasNotificationPermission.asStateFlow()

    private val _topLevelFolders = MutableStateFlow<List<String>>(emptyList())
    val topLevelFolders: StateFlow<List<String>> = _topLevelFolders.asStateFlow()

    private val _snapshotsState = MutableStateFlow(SnapshotsUiState())
    val snapshotsState: StateFlow<SnapshotsUiState> = _snapshotsState.asStateFlow()

    private val _updateState = MutableStateFlow(UpdateUiState())
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    init {
        observeWorkManagerStatus()
        observeBackupLogs()
        checkForAppUpdateIfProd()
    }

    fun updatePermissionState(hasAccess: Boolean) {
        _hasAllFilesAccess.value = hasAccess
    }

    fun updateNotificationPermission(granted: Boolean) {
        _hasNotificationPermission.value = granted
    }

    fun updateTopLevelFolders(folders: List<String>) {
        _topLevelFolders.value = folders
    }

    fun updateConfig(config: PbsConnectionConfig, secretToken: String) {
        _config.value = config
        _secretToken.value = secretToken
        try {
            configRepo.saveConfig(config, secretToken)
            _errorMessage.value = null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save the PBS configuration", e)
            _errorMessage.value = getApplication<Application>().getString(R.string.error_config_save_failed)
        }
    }

    /**
     * Persists folder exclusions without reading or overwriting the encrypted API token.
     */
    fun updateExcludedFolders(excludedFolders: Set<String>) {
        val updated = _config.value.copy(userExcludedFolders = excludedFolders)
        _config.value = updated
        configRepo.saveExcludedFolders(excludedFolders)
    }

    fun reloadConfigFromEnv() {
        try {
            _config.value = configRepo.resetToEnvDefaults()
            _secretToken.value = currentSecretToken()
            _errorMessage.value = null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to reload the PBS configuration from the environment", e)
            _errorMessage.value = getApplication<Application>().getString(R.string.error_config_load_failed)
        }
    }

    /**
     * Loads the API token into the UI state, used when the server configuration tab is opened.
     */
    fun loadSecretTokenForEditing() {
        _secretToken.value = currentSecretToken()
    }

    /**
     * Drops the API token from the UI state, used when the server configuration tab is closed.
     */
    fun clearSecretToken() {
        _secretToken.value = ""
    }

    fun clearLog() {
        BackupLogBus.clear()
        _logLines.value = emptyList()
    }

    fun dismissUpdateBanner() {
        _updateState.update { it.copy(dismissed = true) }
    }

    fun consumeUpdateStatusMessage() {
        _updateState.update { it.copy(statusMessage = null) }
    }

    fun checkForUpdateManually() {
        val current = _updateState.value
        if (current.isChecking || current.isDownloading) return

        val app = getApplication<Application>()
        _updateState.update {
            it.copy(
                isChecking = true,
                statusMessage = null,
                errorMessage = null,
            )
        }

        viewModelScope.launch {
            AppUpdater.checkForUpdate(app, BuildConfig.VERSION_NAME, force = true).fold(
                onSuccess = { release ->
                    if (release != null) {
                        _updateState.value = UpdateUiState(
                            availableRelease = release,
                            dismissed = false,
                        )
                    } else {
                        _updateState.update {
                            it.copy(
                                isChecking = false,
                                statusMessage = app.getString(R.string.update_up_to_date, BuildConfig.VERSION_NAME),
                            )
                        }
                    }
                },
                onFailure = { throwable ->
                    val detail = throwable.message ?: "unknown"
                    _updateState.update {
                        it.copy(
                            isChecking = false,
                            statusMessage = app.getString(R.string.error_update_check_failed, detail),
                        )
                    }
                },
            )
        }
    }

    fun installAvailableUpdate() {
        val release = _updateState.value.availableRelease ?: return
        if (_updateState.value.isDownloading) return

        val app = getApplication<Application>()
        _updateState.update {
            it.copy(
                isDownloading = true,
                downloadProgress = 0f,
                errorMessage = null,
                needsInstallPermissionHint = false,
            )
        }

        viewModelScope.launch {
            val downloadResult = AppUpdater.downloadApk(app, release) { progress ->
                _updateState.update { it.copy(downloadProgress = progress) }
            }
            downloadResult.fold(
                onSuccess = { apkFile ->
                    val installResult = AppUpdater.installApk(app, apkFile)
                    _updateState.update {
                        it.copy(
                            isDownloading = false,
                            needsInstallPermissionHint =
                                installResult == InstallLaunchResult.NeedsUnknownSourcesPermission,
                        )
                    }
                },
                onFailure = { throwable ->
                    val detail = throwable.message ?: "unknown"
                    _updateState.update {
                        it.copy(
                            isDownloading = false,
                            errorMessage = app.getString(R.string.error_update_download_failed, detail),
                        )
                    }
                },
            )
        }
    }

    private fun checkForAppUpdateIfProd() {
        val app = getApplication<Application>()
        val isDebuggable = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (isDebuggable) return

        viewModelScope.launch {
            AppUpdater.checkForUpdate(app, BuildConfig.VERSION_NAME).onSuccess { release ->
                if (release != null) {
                    _updateState.value = UpdateUiState(availableRelease = release)
                }
            }
        }
    }

    fun checkVersion() {
        val app = getApplication<Application>()
        appendLogLine("==> ${app.getString(R.string.log_native_binary_version)}:")
        viewModelScope.launch {
            runner.checkVersionFlow().collect { line ->
                appendLogLine(line)
            }
        }
    }

    fun testConnection() = runJob { runner.testConnection(it) }

    fun refreshSnapshots(force: Boolean = true) {
        val state = _snapshotsState.value
        if (state.isLoading) return
        if (!force && state.hasLoaded) return

        val currentConfig = _config.value
        if (currentConfig.repository.isBlank()) {
            _snapshotsState.value = SnapshotsUiState(
                hasLoaded = false,
                error = getApplication<Application>().getString(R.string.error_repository_empty),
            )
            return
        }

        _snapshotsState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            val result = runner.listSnapshots(PbsRunnerConfig(currentConfig, currentSecretToken()))
            result.fold(
                onSuccess = { list ->
                    _snapshotsState.value = SnapshotsUiState(
                        snapshots = list,
                        isLoading = false,
                        hasLoaded = true,
                        error = null,
                    )
                },
                onFailure = { throwable ->
                    _snapshotsState.update {
                        it.copy(
                            isLoading = false,
                            hasLoaded = true,
                            error = throwable.message ?: getApplication<Application>().getString(
                                R.string.error_snapshots_load_failed,
                            ),
                        )
                    }
                },
            )
        }
    }

    fun startBackup() {
        if (_isRunning.value) return
        val currentConfig = _config.value

        _isRunning.value = true
        _logLines.value = emptyList()

        // The secret token is deliberately not part of the work input data:
        // WorkManager stores input data in plain text inside its internal database.
        // The worker reads it back from the encrypted PbsConfigRepository instead.
        val inputData = Data.Builder()
            .putString("repository", currentConfig.repository)
            .putString("namespace", currentConfig.namespace)
            .putString("backupId", currentConfig.backupId)
            .putString("fingerprint", currentConfig.fingerprint)
            .putStringArray("excludedFolders", currentConfig.userExcludedFolders.toTypedArray())
            .build()

        val workRequest = OneTimeWorkRequestBuilder<BackupForegroundWorker>()
            .setInputData(inputData)
            .build()

        workManager.enqueueUniqueWork(
            BackupForegroundWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            workRequest,
        )
    }

    fun stopBackup() {
        val app = getApplication<Application>()
        workManager.cancelUniqueWork(BackupForegroundWorker.UNIQUE_WORK_NAME)
        appendLogLine(app.getString(R.string.log_backup_cancelled))
        _isRunning.value = false
    }

    private fun observeWorkManagerStatus() {
        viewModelScope.launch {
            workManager.getWorkInfosForUniqueWorkFlow(BackupForegroundWorker.UNIQUE_WORK_NAME)
                .collect { workInfos ->
                    val info = workInfos.firstOrNull() ?: return@collect
                    val running = info.state == WorkInfo.State.RUNNING || info.state == WorkInfo.State.ENQUEUED
                    _isRunning.value = running
                    if (running && _logLines.value.isEmpty()) {
                        val buffered = BackupLogBus.snapshot()
                        if (buffered.isNotEmpty()) {
                            _logLines.value = buffered
                        }
                    }
                }
        }
    }

    private fun observeBackupLogs() {
        viewModelScope.launch {
            BackupLogBus.events.collect { line ->
                appendLogLine(line)
            }
        }
    }

    private fun runJob(job: (PbsRunnerConfig) -> Flow<String>) {
        if (_isRunning.value) return
        val currentConfig = _config.value
        _isRunning.value = true
        _logLines.value = emptyList()
        viewModelScope.launch {
            try {
                job(PbsRunnerConfig(currentConfig, currentSecretToken())).collect { line ->
                    if (!line.startsWith(PbsProcessRunner.EXIT_CODE_MARKER)) {
                        appendLogLine(line)
                    }
                }
            } finally {
                _isRunning.value = false
            }
        }
    }

    private fun currentSecretToken(): String =
        try {
            configRepo.loadSecretToken()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read the PBS API token", e)
            _errorMessage.value = getApplication<Application>().getString(R.string.error_config_load_failed)
            ""
        }

    private fun loadConfigSafely(): PbsConnectionConfig =
        try {
            configRepo.loadConfig()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load the PBS configuration", e)
            _errorMessage.value = getApplication<Application>().getString(R.string.error_config_load_failed)
            PbsConnectionConfig(repository = "", namespace = "", backupId = "")
        }

    private fun appendLogLine(line: String) {
        _logLines.update { current ->
            if (current.size >= MAX_LOG_LINES) {
                current.drop(current.size - MAX_LOG_LINES + 1) + line
            } else {
                current + line
            }
        }
    }

    companion object {
        private const val TAG = "BackupViewModel"
        private const val MAX_LOG_LINES = 1000
    }
}

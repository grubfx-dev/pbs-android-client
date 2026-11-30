package dev.grubfx.pbs.android.client.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.grubfx.pbs.android.client.R
import dev.grubfx.pbs.android.client.data.PbsConfigRepository
import dev.grubfx.pbs.android.client.engine.BackupForegroundWorker
import dev.grubfx.pbs.android.client.engine.PbsProcessRunner
import dev.grubfx.pbs.android.client.engine.PbsRunnerConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Holds the configuration, permissions, folder scan state, and terminal output of backups.
 *
 * Persisted through activity recreation (e.g. locale changes or rotation).
 */
class BackupViewModel(application: Application) : AndroidViewModel(application) {

    private val configRepo = PbsConfigRepository(application)
    private val runner = PbsProcessRunner(application)
    private val workManager = WorkManager.getInstance(application)

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _config = MutableStateFlow(loadConfigSafely())
    val config: StateFlow<PbsRunnerConfig> = _config.asStateFlow()

    private val _logLines = MutableStateFlow<List<String>>(emptyList())
    val logLines: StateFlow<List<String>> = _logLines.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _hasAllFilesAccess = MutableStateFlow(false)
    val hasAllFilesAccess: StateFlow<Boolean> = _hasAllFilesAccess.asStateFlow()

    private val _topLevelFolders = MutableStateFlow<List<String>>(emptyList())
    val topLevelFolders: StateFlow<List<String>> = _topLevelFolders.asStateFlow()

    /** Guards against duplicate log entries, the WorkManager progress flow re-emits. */
    private var lastProgressLog: String? = null

    init {
        observeWorkManagerStatus()
    }

    fun updatePermissionState(hasAccess: Boolean) {
        _hasAllFilesAccess.value = hasAccess
    }

    fun updateTopLevelFolders(folders: List<String>) {
        _topLevelFolders.value = folders
    }

    fun updateConfig(config: PbsRunnerConfig) {
        _config.value = config
        try {
            configRepo.saveConfig(config)
            _errorMessage.value = null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save the PBS configuration", e)
            _errorMessage.value = getApplication<Application>().getString(R.string.error_config_save_failed)
        }
    }

    fun reloadConfigFromEnv() {
        try {
            _config.value = configRepo.resetToEnvDefaults()
            _errorMessage.value = null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to reload the PBS configuration from the environment", e)
            _errorMessage.value = getApplication<Application>().getString(R.string.error_config_load_failed)
        }
    }

    fun clearLog() {
        _logLines.value = emptyList()
    }

    fun checkVersion() {
        val app = getApplication<Application>()
        appendLogLine(
            "==> ${app.getString(R.string.log_native_binary_version)}:" + runner.checkVersion()
        )
    }

    fun testConnection() = runJob { runner.testConnection(it) }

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
                    _isRunning.value = info.state == WorkInfo.State.RUNNING || info.state == WorkInfo.State.ENQUEUED

                    val progressLog = info.progress.getString(BackupForegroundWorker.KEY_PROGRESS_LOG)
                    if (!progressLog.isNullOrBlank() && progressLog != lastProgressLog) {
                        lastProgressLog = progressLog
                        appendLogLine(progressLog)
                    }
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
                job(currentConfig).collect { line ->
                    if (!line.startsWith(PbsProcessRunner.EXIT_CODE_MARKER)) {
                        appendLogLine(line)
                    }
                }
            } finally {
                _isRunning.value = false
            }
        }
    }

    private fun loadConfigSafely(): PbsRunnerConfig =
        try {
            configRepo.loadConfig()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load the PBS configuration", e)
            _errorMessage.value = getApplication<Application>().getString(R.string.error_config_load_failed)
            PbsRunnerConfig(repository = "", namespace = "", backupId = "", secretToken = "")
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

package dev.grubfx.pbs.android.client.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.grubfx.pbs.android.client.R
import dev.grubfx.pbs.android.client.data.PbsConfigRepository
import dev.grubfx.pbs.android.client.engine.PbsProcessRunner
import dev.grubfx.pbs.android.client.engine.PbsRunnerConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Holds the configuration and the state of the running backup.
 *
 * A [android.app.LocaleManager] language change recreates the Activity, so the log and the
 * running job live in a ViewModel to survive that recreation. Switching the language
 * therefore does not abort a backup that is in flight.
 */
class BackupViewModel(application: Application) : AndroidViewModel(application) {

    private val configRepo = PbsConfigRepository(application)
    private val runner = PbsProcessRunner(application)

    private val _config = MutableStateFlow(configRepo.loadConfig())
    val config: StateFlow<PbsRunnerConfig> = _config.asStateFlow()

    private val _logLines = MutableStateFlow<List<String>>(emptyList())
    val logLines: StateFlow<List<String>> = _logLines.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    fun updateConfig(config: PbsRunnerConfig) {
        _config.value = config
        configRepo.saveConfig(config)
    }

    fun reloadConfigFromEnv() {
        _config.value = configRepo.resetToEnvDefaults()
    }

    fun clearLog() {
        _logLines.value = emptyList()
    }

    fun checkVersion() {
        val app = getApplication<Application>()
        _logLines.value = _logLines.value +
            "==> ${app.getString(R.string.log_native_binary_version)}:" +
            runner.checkVersion()
    }
    fun testConnection() = runJob { runner.testConnection(it) }

    fun startBackup() = runJob { runner.runBackup(it) }

    private fun runJob(job: (PbsRunnerConfig) -> Flow<String>) {
        if (_isRunning.value) return
        val config = _config.value
        _isRunning.value = true
        _logLines.value = emptyList()
        viewModelScope.launch {
            try {
                job(config).collect { line ->
                    _logLines.value = _logLines.value + line
                }
            } finally {
                _isRunning.value = false
            }
        }
    }
}

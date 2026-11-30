package dev.grubfx.pbs.android.client.engine

import android.content.Context
import dev.grubfx.pbs.android.client.R
import dev.grubfx.pbs.android.client.data.ExcludeGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

data class PbsRunnerConfig(
    val repository: String,
    val namespace: String,
    val backupId: String,
    val secretToken: String,
    val fingerprint: String = "",
    val encryptionKeyPath: String? = null,
    val userExcludedFolders: Set<String> = emptySet(),
) {
    /** Redacts the secret token so the configuration can never leak through logs or crash reports. */
    override fun toString(): String =
        "PbsRunnerConfig(repository=$repository, namespace=$namespace, " +
            "backupId=$backupId, secretToken=***, fingerprint=$fingerprint, " +
            "encryptionKeyPath=$encryptionKeyPath, userExcludedFolders=$userExcludedFolders)"
}

class PbsProcessRunner(private val context: Context) {

    private val binaryFile: File
        get() = File(context.applicationInfo.nativeLibraryDir, "libpbsclient.so")

    private val cacheDir: File
        get() = File(context.cacheDir, "pbs_cache").apply { mkdirs() }

    private val filesDir: File
        get() = File(context.filesDir, "pbs_home").apply { mkdirs() }

    private val tmpDir: File
        get() = File(context.cacheDir, "pbs_tmp").apply { mkdirs() }

    fun checkVersion(): String {
        if (!binaryFile.exists()) {
            return context.getString(R.string.error_binary_missing, binaryFile.absolutePath)
        }
        var process: Process? = null
        return try {
            val pb = ProcessBuilder(binaryFile.absolutePath, "version").apply {
                redirectErrorStream(true)
                setupEnvironment(this, "")
            }
            val proc = pb.start().also { process = it }
            val output = proc.inputStream.bufferedReader().readText().trim()
            val exitCode = proc.waitFor()
            output.ifBlank {
                context.getString(R.string.version_check_finished, exitCode)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            context.getString(R.string.error_execution_failed, e.message.orEmpty())
        } finally {
            process?.let {
                if (it.isAlive) {
                    it.destroyForcibly()
                }
            }
        }
    }

    fun testConnection(config: PbsRunnerConfig): Flow<String> = flow {
        if (!binaryFile.exists()) {
            emit(context.getString(R.string.error_binary_not_found, binaryFile.absolutePath))
            return@flow
        }
        if (config.repository.isBlank()) {
            emit(context.getString(R.string.error_repository_empty))
            return@flow
        }

        val cmd = mutableListOf(
            binaryFile.absolutePath,
            "snapshot",
            "list",
            "--repository",
            config.repository,
        )
        if (config.namespace.isNotBlank()) {
            cmd.add("--ns")
            cmd.add(config.namespace)
        }

        emit("$ proxmox-backup-client snapshot list --repository ${config.repository}" +
            (if (config.namespace.isNotBlank()) " --ns ${config.namespace}" else ""))

        executeCommandFlow(cmd, config).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    fun runBackup(config: PbsRunnerConfig): Flow<String> = flow {
        if (!binaryFile.exists()) {
            emit(context.getString(R.string.error_binary_not_found, binaryFile.absolutePath))
            return@flow
        }
        if (config.repository.isBlank()) {
            emit(context.getString(R.string.error_repository_empty))
            return@flow
        }

        val cmd = mutableListOf(
            binaryFile.absolutePath,
            "backup",
            "storage.pxar:/storage/emulated/0",
            "--repository", config.repository,
            "--backup-id", config.backupId.ifBlank { "android-device" },
            "--change-detection-mode", "metadata",
        )

        if (config.namespace.isNotBlank()) {
            cmd.add("--ns")
            cmd.add(config.namespace)
        }

        val excludeArgs = ExcludeGenerator.buildExcludeArgs(config.userExcludedFolders)
        cmd.addAll(excludeArgs)

        if (!config.encryptionKeyPath.isNullOrBlank()) {
            cmd.add("--keyfile")
            cmd.add(config.encryptionKeyPath)
            cmd.add("--crypt-mode")
            cmd.add("encrypt")
        }

        emit(
            context.getString(
                R.string.log_backup_start,
                config.repository,
                config.namespace.ifBlank { "<root>" },
                config.backupId,
            ),
        )
        emit(
            context.getString(
                R.string.log_excluded_folders,
                config.userExcludedFolders.size,
                config.userExcludedFolders.sorted().joinToString(", ")
                    .ifBlank { context.getString(R.string.value_none) },
            ),
        )

        executeCommandFlow(cmd, config).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    private fun executeCommandFlow(cmd: List<String>, config: PbsRunnerConfig): Flow<String> = flow {
        val pb = ProcessBuilder(cmd).apply {
            directory(filesDir)
            redirectErrorStream(true)
            setupEnvironment(this, config.secretToken, config.fingerprint)
        }

        var process: Process? = null
        try {
            val proc = pb.start().also { process = it }
            val reader = BufferedReader(InputStreamReader(proc.inputStream))
            var line: String?

            while (reader.readLine().also { line = it } != null) {
                line?.let { emit(it) }
            }

            val exitCode = proc.waitFor()
            emit(context.getString(R.string.log_exit_code, exitCode))
            emit(EXIT_CODE_MARKER + exitCode)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emit(context.getString(R.string.error_execution, e.message.orEmpty()))
        } finally {
            process?.let {
                if (it.isAlive) {
                    it.destroyForcibly()
                }
            }
        }
    }

    private fun setupEnvironment(pb: ProcessBuilder, secretToken: String, fingerprint: String = "") {
        pb.environment().apply {
            put("HOME", filesDir.absolutePath)
            put("TMPDIR", tmpDir.absolutePath)
            put("XDG_CACHE_HOME", cacheDir.absolutePath)
            put("XDG_CONFIG_HOME", filesDir.absolutePath)
            put("PROXMOX_BACKUP_CACHE_DIR", cacheDir.absolutePath)
            if (secretToken.isNotBlank()) {
                put("PBS_PASSWORD", secretToken)
            }
            if (fingerprint.isNotBlank()) {
                put("PBS_FINGERPRINT", fingerprint)
            }
        }
    }

    companion object {
        /**
         * Locale-independent prefix used to transport the process exit status.
         *
         * The marker line is consumed by [BackupForegroundWorker] and filtered out of the
         * user visible terminal output, so that the result never depends on the UI language.
         */
        const val EXIT_CODE_MARKER = "[exit-code]:"
    }
}

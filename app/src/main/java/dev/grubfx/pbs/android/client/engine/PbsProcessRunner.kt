package dev.grubfx.pbs.android.client.engine

import android.content.Context
import android.os.Environment
import dev.grubfx.pbs.android.client.R
import dev.grubfx.pbs.android.client.data.ExcludeGenerator
import dev.grubfx.pbs.android.client.data.PbsSnapshot
import dev.grubfx.pbs.android.client.data.SnapshotParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

/**
 * Public, non-secret part of the PBS connection.
 *
 * This is the model the UI layer works with. It deliberately carries no credential, so it
 * can be exposed through a StateFlow without leaking the API token into the composable layer
 * or into the state of a configuration change.
 */
data class PbsConnectionConfig(
    val repository: String,
    val namespace: String,
    val backupId: String,
    val fingerprint: String = "",
    val encryptionKeyPath: String? = null,
    val userExcludedFolders: Set<String> = emptySet(),
) {
    override fun toString(): String =
        "PbsConnectionConfig(repository=$repository, namespace=$namespace, " +
            "backupId=$backupId, fingerprint=$fingerprint, " +
            "encryptionKeyPath=$encryptionKeyPath, userExcludedFolders=$userExcludedFolders)"
}

/**
 * Complete configuration including the credential, only used inside the engine layer.
 */
data class PbsRunnerConfig(
    val connection: PbsConnectionConfig,
    val secretToken: String,
) {
    /** Redacts the secret token so the configuration can never leak through logs or crash reports. */
    override fun toString(): String =
        "PbsRunnerConfig(connection=$connection, secretToken=***)"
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

    /**
     * Primary shared storage of the device. Resolved dynamically so that the backup source
     * always matches the directory the folder scan operates on.
     */
    private val storageRoot: File
        get() = Environment.getExternalStorageDirectory()

    /**
     * Version check that runs the child process on the IO dispatcher.
     */
    fun checkVersionFlow(): Flow<String> = flow {
        if (!binaryFile.exists()) {
            emit(context.getString(R.string.error_binary_missing, binaryFile.absolutePath))
            return@flow
        }
        val pb = ProcessBuilder(binaryFile.absolutePath, "version").apply {
            redirectErrorStream(true)
            setupEnvironment(this, "")
        }

        var process: Process? = null
        try {
            val proc = pb.start().also { process = it }
            val output = proc.inputStream.bufferedReader().readText().trim()
            val exitCode = proc.waitFor()
            emit(
                output.ifBlank { context.getString(R.string.version_check_finished, exitCode) },
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emit(context.getString(R.string.error_execution_failed, e.message.orEmpty()))
        } finally {
            process?.let {
                if (it.isAlive) {
                    it.destroyForcibly()
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    fun testConnection(config: PbsRunnerConfig): Flow<String> = flow {
        if (!binaryFile.exists()) {
            emit(context.getString(R.string.error_binary_not_found, binaryFile.absolutePath))
            return@flow
        }
        val repository = config.connection.repository
        val namespace = config.connection.namespace
        if (repository.isBlank()) {
            emit(context.getString(R.string.error_repository_empty))
            return@flow
        }

        val cmd = mutableListOf(
            binaryFile.absolutePath,
            "snapshot",
            "list",
            "--repository",
            repository,
        )
        if (namespace.isNotBlank()) {
            cmd.add("--ns")
            cmd.add(namespace)
        }

        emit(
            "$ proxmox-backup-client snapshot list --repository $repository" +
                (if (namespace.isNotBlank()) " --ns $namespace" else ""),
        )

        executeCommandFlow(cmd, config).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    /**
     * Fetches and parses all snapshots in the configured repository/namespace using
     * `proxmox-backup-client snapshot list --output-format json`.
     */
    suspend fun listSnapshots(config: PbsRunnerConfig): Result<List<PbsSnapshot>> =
        withContext(Dispatchers.IO) {
            if (!binaryFile.exists()) {
                return@withContext Result.failure(
                    IllegalStateException(context.getString(R.string.error_binary_not_found, binaryFile.absolutePath)),
                )
            }
            val repository = config.connection.repository
            val namespace = config.connection.namespace
            if (repository.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException(context.getString(R.string.error_repository_empty)),
                )
            }

            val cmd = mutableListOf(
                binaryFile.absolutePath,
                "snapshot",
                "list",
                "--output-format",
                "json",
                "--repository",
                repository,
            )
            if (namespace.isNotBlank()) {
                cmd.add("--ns")
                cmd.add(namespace)
            }

            var process: Process? = null
            try {
                val pb = ProcessBuilder(cmd).apply {
                    directory(filesDir)
                    redirectErrorStream(false)
                    setupEnvironment(this, config.secretToken, config.connection.fingerprint)
                }
                val proc = pb.start().also { process = it }
                val (stdout, stderr) = coroutineScope {
                    val outDeferred = async { proc.inputStream.bufferedReader().readText() }
                    val errDeferred = async { proc.errorStream.bufferedReader().readText() }
                    outDeferred.await() to errDeferred.await()
                }
                val exitCode = proc.waitFor()
                if (exitCode != 0) {
                    val message = stderr.trim().ifBlank {
                        stdout.trim().ifBlank { context.getString(R.string.log_exit_code, exitCode) }
                    }
                    return@withContext Result.failure(IllegalStateException(message))
                }
                Result.success(SnapshotParser.parseJson(stdout))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Result.failure(e)
            } finally {
                process?.let {
                    if (it.isAlive) {
                        it.destroyForcibly()
                    }
                }
            }
        }

    fun runBackup(config: PbsRunnerConfig): Flow<String> = flow {
        if (!binaryFile.exists()) {
            emit(context.getString(R.string.error_binary_not_found, binaryFile.absolutePath))
            return@flow
        }
        val connection = config.connection
        if (connection.repository.isBlank()) {
            emit(context.getString(R.string.error_repository_empty))
            return@flow
        }

        val cmd = mutableListOf(
            binaryFile.absolutePath,
            "backup",
            "storage.pxar:${storageRoot.absolutePath}",
            "--repository", connection.repository,
            "--backup-id", connection.backupId.ifBlank { "android-device" },
            "--change-detection-mode", "metadata",
        )

        if (connection.namespace.isNotBlank()) {
            cmd.add("--ns")
            cmd.add(connection.namespace)
        }

        val excludeArgs = ExcludeGenerator.buildExcludeArgs(connection.userExcludedFolders)
        cmd.addAll(excludeArgs)

        if (!connection.encryptionKeyPath.isNullOrBlank()) {
            cmd.add("--keyfile")
            cmd.add(connection.encryptionKeyPath)
            cmd.add("--crypt-mode")
            cmd.add("encrypt")
        }

        emit(
            context.getString(
                R.string.log_backup_start,
                connection.repository,
                connection.namespace.ifBlank { "<root>" },
                connection.backupId,
            ),
        )
        emit(
            context.getString(
                R.string.log_excluded_folders,
                connection.userExcludedFolders.size,
                connection.userExcludedFolders.sorted().joinToString(", ")
                    .ifBlank { context.getString(R.string.value_none) },
            ),
        )

        executeCommandFlow(cmd, config).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    private fun executeCommandFlow(cmd: List<String>, config: PbsRunnerConfig): Flow<String> = flow {
        val pb = ProcessBuilder(cmd).apply {
            directory(filesDir)
            redirectErrorStream(true)
            setupEnvironment(this, config.secretToken, config.connection.fingerprint)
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
            // Do not inherit the environment of the app process, only pass what the CLI needs.
            clear()
            put("HOME", filesDir.absolutePath)
            put("TMPDIR", tmpDir.absolutePath)
            put("XDG_CACHE_HOME", cacheDir.absolutePath)
            put("XDG_CONFIG_HOME", filesDir.absolutePath)
            put("PROXMOX_BACKUP_CACHE_DIR", cacheDir.absolutePath)
            // Minimal PATH so the binary can find the system libraries it links against.
            put("PATH", "/system/bin:/system/xbin:/vendor/bin")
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

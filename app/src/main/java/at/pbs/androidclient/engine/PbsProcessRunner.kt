package at.pbs.androidclient.engine

import android.content.Context
import at.pbs.androidclient.data.ExcludeGenerator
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
)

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
            return "Binary missing at ${binaryFile.absolutePath}"
        }
        return try {
            val pb = ProcessBuilder(binaryFile.absolutePath, "version")
            setupEnvironment(pb, "")
            val process = pb.start()
            val output = process.inputStream.bufferedReader().readText()
            process.waitFor()
            output.ifBlank { "Version check returned empty output." }
        } catch (e: Exception) {
            "Execution failed: ${e.message}"
        }
    }

    fun runBackup(config: PbsRunnerConfig): Flow<String> = flow {
        if (!binaryFile.exists()) {
            emit("Error: Binary not found at ${binaryFile.absolutePath}")
            return@flow
        }

        val cmd = mutableListOf(
            binaryFile.absolutePath,
            "backup",
            "storage.pxar:/storage/emulated/0",
            "--repository", config.repository,
            "--ns", config.namespace,
            "--backup-id", config.backupId,
            "--change-detection-mode", "metadata",
        )

        val excludeArgs = ExcludeGenerator.buildExcludeArgs(config.userExcludedFolders)
        cmd.addAll(excludeArgs)

        if (!config.encryptionKeyPath.isNullOrBlank()) {
            cmd.add("--keyfile")
            cmd.add(config.encryptionKeyPath)
            cmd.add("--crypt-mode")
            cmd.add("encrypt")
        }

        val pb = ProcessBuilder(cmd).apply {
            directory(filesDir)
            redirectErrorStream(true)
            setupEnvironment(this, config.secretToken, config.fingerprint)
        }

        try {
            val process = pb.start()
            val reader = BufferedReader(InputStreamReader(process.inputStream))
            var line: String?

            while (reader.readLine().also { line = it } != null) {
                line?.let { emit(it) }
            }

            val exitCode = process.waitFor()
            emit("Process finished with exit code: $exitCode")
        } catch (e: Exception) {
            emit("Backup error: ${e.message}")
        }
    }.flowOn(Dispatchers.IO)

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
}

package dev.grubfx.pbs.android.client.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dev.grubfx.pbs.android.client.BuildConfig
import dev.grubfx.pbs.android.client.engine.PbsRunnerConfig

class PbsConfigRepository(context: Context) {

    private val prefs: SharedPreferences = createPreferences(context.applicationContext)

    private fun createPreferences(appContext: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                PREFS_FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (_: Exception) {
            appContext.getSharedPreferences(PREFS_FILE_NAME_FALLBACK, Context.MODE_PRIVATE)
        }
    }

    fun loadConfig(): PbsRunnerConfig {
        val currentEnvSignature = listOf(
            BuildConfig.PBS_REPOSITORY,
            BuildConfig.PBS_NAMESPACE,
            BuildConfig.PBS_BACKUP_ID,
            BuildConfig.PBS_SECRET_TOKEN,
            BuildConfig.PBS_FINGERPRINT,
        ).joinToString("|")

        val lastEnvSignature = prefs.getString(KEY_ENV_SIGNATURE, null)
        if (lastEnvSignature != currentEnvSignature && BuildConfig.PBS_REPOSITORY.isNotBlank()) {
            prefs.edit().putString(KEY_ENV_SIGNATURE, currentEnvSignature).apply()
            return resetToEnvDefaults()
        }

        val savedRepo = prefs.getString(KEY_REPOSITORY, null)
        val savedNs = prefs.getString(KEY_NAMESPACE, null)
        val savedBackupId = prefs.getString(KEY_BACKUP_ID, null)
        val savedToken = prefs.getString(KEY_SECRET_TOKEN, null)
        val savedFingerprint = prefs.getString(KEY_FINGERPRINT, null)
        val savedExcludes = prefs.getStringSet(KEY_EXCLUDED_FOLDERS, emptySet()) ?: emptySet()

        return PbsRunnerConfig(
            repository = savedRepo?.takeIf { it.isNotBlank() } ?: BuildConfig.PBS_REPOSITORY,
            namespace = savedNs?.takeIf { it.isNotBlank() } ?: BuildConfig.PBS_NAMESPACE,
            backupId = savedBackupId?.takeIf { it.isNotBlank() }
                ?: BuildConfig.PBS_BACKUP_ID.ifBlank { "android-device" },
            secretToken = savedToken?.takeIf { it.isNotBlank() } ?: BuildConfig.PBS_SECRET_TOKEN,
            fingerprint = savedFingerprint?.takeIf { it.isNotBlank() } ?: BuildConfig.PBS_FINGERPRINT,
            userExcludedFolders = savedExcludes.toSet(),
        )
    }

    fun saveConfig(config: PbsRunnerConfig) {
        prefs.edit()
            .putString(KEY_REPOSITORY, config.repository.trim())
            .putString(KEY_NAMESPACE, config.namespace.trim())
            .putString(KEY_BACKUP_ID, config.backupId.trim().ifBlank { "android-device" })
            .putString(KEY_SECRET_TOKEN, config.secretToken.trim())
            .putString(KEY_FINGERPRINT, config.fingerprint.trim())
            .putStringSet(KEY_EXCLUDED_FOLDERS, config.userExcludedFolders.toSet())
            .apply()
    }

    fun resetToEnvDefaults(): PbsRunnerConfig {
        val currentExcludes = prefs.getStringSet(KEY_EXCLUDED_FOLDERS, emptySet()) ?: emptySet()
        val envConfig = PbsRunnerConfig(
            repository = BuildConfig.PBS_REPOSITORY,
            namespace = BuildConfig.PBS_NAMESPACE,
            backupId = BuildConfig.PBS_BACKUP_ID.ifBlank { "android-device" },
            secretToken = BuildConfig.PBS_SECRET_TOKEN,
            fingerprint = BuildConfig.PBS_FINGERPRINT,
            userExcludedFolders = currentExcludes.toSet(),
        )
        saveConfig(envConfig)
        return envConfig
    }

    companion object {
        private const val PREFS_FILE_NAME = "pbs_encrypted_config"
        private const val PREFS_FILE_NAME_FALLBACK = "pbs_config_fallback"

        private const val KEY_REPOSITORY = "repository"
        private const val KEY_NAMESPACE = "namespace"
        private const val KEY_BACKUP_ID = "backup_id"
        private const val KEY_SECRET_TOKEN = "secret_token"
        private const val KEY_FINGERPRINT = "fingerprint"
        private const val KEY_EXCLUDED_FOLDERS = "excluded_folders"
        private const val KEY_ENV_SIGNATURE = "env_signature"
    }
}

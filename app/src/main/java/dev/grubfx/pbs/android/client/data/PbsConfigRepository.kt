package dev.grubfx.pbs.android.client.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.core.content.edit
import dev.grubfx.pbs.android.client.BuildConfig
import dev.grubfx.pbs.android.client.engine.PbsConnectionConfig
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Persists application configuration using Android KeyStore with AES-256-GCM encryption.
 * Avoids deprecated EncryptedSharedPreferences while securing sensitive tokens.
 */
class PbsConfigRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_FILE_NAME, Context.MODE_PRIVATE)

    /**
     * Loads the non-secret part of the configuration. Safe to hand out to the UI layer.
     */
    fun loadConfig(): PbsConnectionConfig {
        val currentEnvSignature = envSignature()
        val lastEnvSignature = prefs.getString(KEY_ENV_SIGNATURE, null)
        if ((lastEnvSignature != currentEnvSignature) && BuildConfig.PBS_REPOSITORY.isNotBlank()) {
            prefs.edit { putString(KEY_ENV_SIGNATURE, currentEnvSignature) }
            return resetToEnvDefaults()
        }

        val savedRepo = prefs.getString(KEY_REPOSITORY, null)
        val savedNs = prefs.getString(KEY_NAMESPACE, null)
        val savedBackupId = prefs.getString(KEY_BACKUP_ID, null)
        val savedFingerprint = prefs.getString(KEY_FINGERPRINT, null)
        val savedExcludes = prefs.getStringSet(KEY_EXCLUDED_FOLDERS, emptySet()) ?: emptySet()

        return PbsConnectionConfig(
            repository = savedRepo?.takeIf { it.isNotBlank() } ?: BuildConfig.PBS_REPOSITORY,
            namespace = savedNs?.takeIf { it.isNotBlank() } ?: BuildConfig.PBS_NAMESPACE,
            backupId = savedBackupId?.takeIf { it.isNotBlank() }
                ?: BuildConfig.PBS_BACKUP_ID.ifBlank { "android-device" },
            fingerprint = savedFingerprint?.takeIf { it.isNotBlank() } ?: BuildConfig.PBS_FINGERPRINT,
            userExcludedFolders = savedExcludes.toSet(),
        )
    }

    /**
     * Loads the PBS API token. The value is only meant for the engine layer and must never
     * be exposed through a UI state holder.
     */
    fun loadSecretToken(): String {
        val encryptedToken = prefs.getString(KEY_SECRET_TOKEN_ENCRYPTED, null) ?: return ""
        val decrypted = decryptText(encryptedToken)
        return decrypted.takeIf { it.isNotBlank() } ?: BuildConfig.PBS_SECRET_TOKEN
    }

    fun saveConfig(config: PbsConnectionConfig, secretToken: String) {
        val encryptedToken = encryptText(secretToken.trim())

        prefs.edit {
            putString(KEY_REPOSITORY, config.repository.trim())
            putString(KEY_NAMESPACE, config.namespace.trim())
            putString(KEY_BACKUP_ID, config.backupId.trim().ifBlank { "android-device" })
            putString(KEY_SECRET_TOKEN_ENCRYPTED, encryptedToken)
            putString(KEY_FINGERPRINT, config.fingerprint.trim())
            putStringSet(KEY_EXCLUDED_FOLDERS, config.userExcludedFolders.toSet())
        }
    }

    /**
     * Persists only the excluded folder selection without touching the stored API token.
     */
    fun saveExcludedFolders(excludedFolders: Set<String>) {
        prefs.edit {
            putStringSet(KEY_EXCLUDED_FOLDERS, excludedFolders.toSet())
        }
    }

    fun resetToEnvDefaults(): PbsConnectionConfig {
        val currentExcludes = prefs.getStringSet(KEY_EXCLUDED_FOLDERS, emptySet()) ?: emptySet()
        val envConfig = PbsConnectionConfig(
            repository = BuildConfig.PBS_REPOSITORY,
            namespace = BuildConfig.PBS_NAMESPACE,
            backupId = BuildConfig.PBS_BACKUP_ID.ifBlank { "android-device" },
            fingerprint = BuildConfig.PBS_FINGERPRINT,
            userExcludedFolders = currentExcludes.toSet(),
        )
        saveConfig(envConfig, BuildConfig.PBS_SECRET_TOKEN)
        return envConfig
    }

    /**
     * Digest of the build-time environment values.
     *
     * Only the hash is persisted: the raw list contains the PBS secret token, which must
     * never be written to the unencrypted preferences file. The signature is exclusively
     * used for equality comparison, so hashing has identical semantics.
     */
    private fun envSignature(): String =
        MessageDigest.getInstance("SHA-256")
            .digest(
                listOf(
                    BuildConfig.PBS_REPOSITORY,
                    BuildConfig.PBS_NAMESPACE,
                    BuildConfig.PBS_BACKUP_ID,
                    BuildConfig.PBS_SECRET_TOKEN,
                    BuildConfig.PBS_FINGERPRINT,
                ).joinToString("|").toByteArray(Charsets.UTF_8),
            )
            .joinToString("") { "%02x".format(it) }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingKey = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        existingKey?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        val keyGenSpec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        keyGenerator.init(keyGenSpec)
        return keyGenerator.generateKey()
    }

    private fun encryptText(plainText: String): String {
        if (plainText.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val iv = cipher.iv
            val encryptedBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))

            val combined = ByteArray(1 + iv.size + encryptedBytes.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(encryptedBytes, 0, combined, 1 + iv.size, encryptedBytes.size)

            Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (e: Exception) {
            Log.e(TAG, "Encryption failed", e)
            throw TokenUnavailableException("The PBS token could not be encrypted", e)
        }
    }

    private fun decryptText(cipherText: String): String {
        if (cipherText.isEmpty()) return ""
        return try {
            val combined = Base64.decode(cipherText, Base64.NO_WRAP)
            if (combined.isEmpty()) return ""
            val ivSize = combined[0].toInt()
            if ((combined.size <= 1 + ivSize)) return ""

            val iv = ByteArray(ivSize)
            System.arraycopy(combined, 1, iv, 0, ivSize)

            val encryptedBytes = ByteArray(combined.size - 1 - ivSize)
            System.arraycopy(combined, 1 + ivSize, encryptedBytes, 0, encryptedBytes.size)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(128, iv)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), spec)

            String(cipher.doFinal(encryptedBytes), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Decryption failed", e)
            // The KeyStore key was invalidated (screen lock change, device reset).
            // Drop the unusable ciphertext so the persisted state stays consistent.
            prefs.edit { remove(KEY_SECRET_TOKEN_ENCRYPTED) }
            throw TokenUnavailableException("The stored PBS token could not be decrypted", e)
        }
    }

    /** Raised when the PBS token can no longer be encrypted or decrypted with the KeyStore key. */
    class TokenUnavailableException(message: String, cause: Throwable? = null) :
        Exception(message, cause)

    companion object {
        private const val TAG = "PbsConfigRepository"
        private const val PREFS_FILE_NAME = "pbs_secure_config"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "pbs_token_encryption_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        private const val KEY_REPOSITORY = "repository"
        private const val KEY_NAMESPACE = "namespace"
        private const val KEY_BACKUP_ID = "backup_id"
        private const val KEY_SECRET_TOKEN_ENCRYPTED = "secret_token_enc"
        private const val KEY_FINGERPRINT = "fingerprint"
        private const val KEY_EXCLUDED_FOLDERS = "excluded_folders"
        private const val KEY_ENV_SIGNATURE = "env_signature"
    }
}

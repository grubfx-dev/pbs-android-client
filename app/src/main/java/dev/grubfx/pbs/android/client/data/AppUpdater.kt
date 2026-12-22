package dev.grubfx.pbs.android.client.data

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

data class AppRelease(
    val version: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long?,
)

sealed interface InstallLaunchResult {
    data object LaunchedInstaller : InstallLaunchResult
    data object NeedsUnknownSourcesPermission : InstallLaunchResult
}

/**
 * Checks GitHub Releases for newer stable versions and handles in-app APK download & install.
 */
object AppUpdater {

    private const val GITHUB_RELEASES_API =
        "https://api.github.com/repos/grubfx-dev/pbs-android-client/releases/latest"
    private const val GITHUB_REPO_PREFIX = "https://github.com/grubfx-dev/pbs-android-client/"
    private const val GITHUB_DOWNLOAD_PREFIX =
        "https://github.com/grubfx-dev/pbs-android-client/releases/download/"

    private const val PREFS_NAME = "pbs_update_prefs"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    private const val CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    private val SEMVER_REGEX = Regex("""(\d+)\.(\d+)\.(\d+)""")

    suspend fun checkForUpdate(
        context: Context,
        currentVersion: String,
        force: Boolean = false,
    ): Result<AppRelease?> = withContext(Dispatchers.IO) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force) {
            val lastCheck = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
            if (now - lastCheck < CHECK_INTERVAL_MS) {
                return@withContext Result.success(null)
            }
        }

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(GITHUB_RELEASES_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "PBS-Client-Android/$currentVersion")
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext Result.failure(IllegalStateException("HTTP $code"))
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            prefs.edit { putLong(KEY_LAST_CHECK_MS, now) }

            val release = parseLatestReleaseJson(body)
            val newer = if (release != null && isNewerVersion(release.version, currentVersion)) {
                release
            } else {
                null
            }
            Result.success(newer)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: AppRelease,
        onProgress: (Float) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        val downloadUrl = release.apkDownloadUrl
            ?: return@withContext Result.failure(IllegalStateException("No APK asset in release"))

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeVersion = release.version.replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
        val targetFile = File(updatesDir, "pbs-client-$safeVersion.apk")

        // Reuse an already-downloaded APK if its size and ZIP header match.
        if (targetFile.exists() && isValidApkFile(targetFile, release.apkSizeBytes)) {
            onProgress(1f)
            return@withContext Result.success(targetFile)
        }

        // Remove stale APKs from previous update attempts.
        updatesDir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".apk") || file.name.endsWith(".apk.tmp")) {
                file.delete()
            }
        }

        val tempFile = File(updatesDir, "pbs-client-$safeVersion.apk.tmp")
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/octet-stream")
                setRequestProperty("User-Agent", "PBS-Client-Android")
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext Result.failure(IllegalStateException("HTTP $code"))
            }

            val totalBytes = connection.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
            if (totalBytes == null || totalBytes <= 0L) {
                onProgress(-1f)
            }

            var downloaded = 0L
            val buffer = ByteArray(16 * 1024)
            connection.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes != null && totalBytes > 0L) {
                            onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }

            if (!isValidApkFile(tempFile, release.apkSizeBytes)) {
                tempFile.delete()
                return@withContext Result.failure(IllegalStateException("Downloaded file is not a valid APK"))
            }

            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            onProgress(1f)
            Result.success(targetFile)
        } catch (e: Exception) {
            tempFile.delete()
            currentCoroutineContext().ensureActive()
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    fun installApk(context: Context, apkFile: File): InstallLaunchResult {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${context.packageName}".toUri(),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settingsIntent)
            return InstallLaunchResult.NeedsUnknownSourcesPermission
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return InstallLaunchResult.LaunchedInstaller
    }

    internal fun parseLatestReleaseJson(jsonText: String): AppRelease? {
        val obj = JSONObject(jsonText)
        if (obj.optBoolean("draft", false) || obj.optBoolean("prerelease", false)) {
            return null
        }

        val tagName = obj.optString("tag_name", "").trim().removePrefix("v")
        if (SEMVER_REGEX.find(tagName) == null) {
            return null
        }

        val htmlUrl = obj.optString("html_url", "").trim()
        if (!htmlUrl.startsWith(GITHUB_REPO_PREFIX)) {
            return null
        }

        var fallbackUrl: String? = null
        var fallbackSize: Long? = null
        val assets = obj.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "")
                val url = asset.optString("browser_download_url", "").trim()
                if (!name.endsWith(".apk", ignoreCase = true) || !url.startsWith(GITHUB_DOWNLOAD_PREFIX)) {
                    continue
                }
                val size = asset.optLong("size", -1L).takeIf { it > 0L }
                if (name == "app-release.apk") {
                    return AppRelease(
                        version = tagName,
                        htmlUrl = htmlUrl,
                        apkDownloadUrl = url,
                        apkSizeBytes = size,
                    )
                }
                if (fallbackUrl == null) {
                    fallbackUrl = url
                    fallbackSize = size
                }
            }
        }

        return AppRelease(
            version = tagName,
            htmlUrl = htmlUrl,
            apkDownloadUrl = fallbackUrl,
            apkSizeBytes = fallbackSize,
        )
    }

    internal fun isNewerVersion(latestTag: String, currentVersion: String): Boolean {
        val latest = parseSemverTuple(latestTag) ?: return false
        val current = parseSemverTuple(currentVersion) ?: return false
        for (i in 0..2) {
            if (latest[i] != current[i]) {
                return latest[i] > current[i]
            }
        }
        return false
    }

    private fun parseSemverTuple(version: String): IntArray? {
        val match = SEMVER_REGEX.find(version) ?: return null
        return intArrayOf(
            match.groupValues[1].toInt(),
            match.groupValues[2].toInt(),
            match.groupValues[3].toInt(),
        )
    }

    private fun isValidApkFile(file: File, expectedSizeBytes: Long?): Boolean {
        if (!file.exists() || file.length() < 4L) return false
        if (expectedSizeBytes != null && expectedSizeBytes > 0L && file.length() != expectedSizeBytes) {
            return false
        }
        val magic = ByteArray(4)
        RandomAccessFile(file, "r").use { raf ->
            if (raf.read(magic) != 4) return false
        }
        // APK files are ZIP archives starting with PK\x03\x04.
        return magic[0] == 0x50.toByte() &&
            magic[1] == 0x4B.toByte() &&
            magic[2] == 0x03.toByte() &&
            magic[3] == 0x04.toByte()
    }
}

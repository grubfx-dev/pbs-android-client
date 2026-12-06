package dev.grubfx.pbs.android.client.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.grubfx.pbs.android.client.MainActivity
import dev.grubfx.pbs.android.client.R
import dev.grubfx.pbs.android.client.data.PbsConfigRepository
import kotlinx.coroutines.CancellationException

class BackupForegroundWorker(
    private val context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override suspend fun doWork(): Result {
        val savedConfig = PbsConfigRepository(context).loadConfig()

        val repository = inputData.getString("repository")?.takeIf { it.isNotBlank() }
            ?: savedConfig.repository
        if (repository.isBlank()) {
            return Result.failure()
        }

        val namespace = inputData.getString("namespace") ?: savedConfig.namespace
        val backupId = inputData.getString("backupId")?.takeIf { it.isNotBlank() }
            ?: savedConfig.backupId
        // The secret token is intentionally not taken from the work input data:
        // WorkManager persists input data in plain text inside its internal database.
        val secretToken = try {
            PbsConfigRepository(context).loadSecretToken()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read the PBS API token", e)
            return Result.failure()
        }
        val fingerprint = inputData.getString("fingerprint") ?: savedConfig.fingerprint
        val excludedFolders = inputData.getNullableStringArray("excludedFolders")
            ?.filterNotNull()?.toSet()
            ?: savedConfig.userExcludedFolders

        val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager).run {
            newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PBSBackup::WakeLock").apply {
                // Long timeout so a full backup cannot outlive it. The lock is released in the
                // finally block, so it never outlives the worker either.
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        }

        var lastExitCode = -1
        var lastNotificationAt = 0L
        try {
            setForeground(createForegroundInfo(context.getString(R.string.notification_starting)))

            val config = PbsRunnerConfig(
                connection = PbsConnectionConfig(
                    repository = repository,
                    namespace = namespace,
                    backupId = backupId,
                    fingerprint = fingerprint,
                    userExcludedFolders = excludedFolders,
                ),
                secretToken = secretToken,
            )

            BackupLogBus.clear()
            val runner = PbsProcessRunner(context)
            runner.runBackup(config).collect { logLine ->
                if (logLine.startsWith(PbsProcessRunner.EXIT_CODE_MARKER)) {
                    lastExitCode = logLine.removePrefix(PbsProcessRunner.EXIT_CODE_MARKER)
                        .trim().toIntOrNull() ?: -1
                } else {
                    BackupLogBus.emit(logLine)
                    setProgress(workDataOf(KEY_PROGRESS_LOG to logLine))
                }

                // Throttle the notification updates: publishing every single CLI line would
                // cause a notification rebind and a database write per line.
                val now = SystemClock.elapsedRealtime()
                if (now - lastNotificationAt >= NOTIFICATION_THROTTLE_MS) {
                    lastNotificationAt = now
                    val displayMsg = when {
                        logLine.startsWith("Upload directory") -> context.getString(R.string.notification_starting)
                        logLine.isNotBlank() -> sanitizeForNotification(logLine)
                        else -> context.getString(R.string.notification_starting)
                    }
                    try {
                        notificationManager.notify(NOTIFICATION_ID, createNotification(displayMsg))
                    } catch (_: SecurityException) {
                        // Notifications may be disabled by the user, ignore silently.
                    }
                }
            }

            val success = lastExitCode == 0
            notifyFinished(success)
            return if (success) {
                Result.success()
            } else {
                Result.failure()
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "PBS backup failed", e)
            notifyFinished(false)
            return Result.failure()
        } finally {
            if (wakeLock.isHeld) {
                wakeLock.release()
            }
        }
    }

    private fun notifyFinished(success: Boolean) {
        val message = if (success) {
            context.getString(R.string.notification_backup_succeeded)
        } else {
            context.getString(R.string.notification_backup_failed)
        }
        try {
            notificationManager.notify(NOTIFICATION_ID, createNotification(message, ongoing = false))
        } catch (_: SecurityException) {
            // Notifications may be disabled by the user, ignore silently.
        }
    }

    private fun createForegroundInfo(message: String): ForegroundInfo {
        createNotificationChannel()
        val notification = createNotification(message)
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun createNotification(message: String, ongoing: Boolean = true): Notification {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notification_title))
            .setContentText(message)
            .setSmallIcon(R.drawable.ic_stat_backup)
            .setContentIntent(pendingIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        notificationManager.createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "BackupForegroundWorker"
        private const val CHANNEL_ID = "pbs_backup_channel"
        private const val NOTIFICATION_ID = 1001
        private const val REDACTED = "***"
        private const val NOTIFICATION_THROTTLE_MS = 1_000L
        private const val WAKE_LOCK_TIMEOUT_MS = 12L * 60 * 60 * 1000 /* 12 hours */

        /** Matches PBS repository strings such as `user@realm!token@host:datastore`. */
        private val REPOSITORY_PATTERN = Regex("""[\w.+-]+@[\w.-]+![\w.-]+@[\w.-]+:\S+""")
        private val URL_PATTERN = Regex("""\b[a-zA-Z][\w+.-]*://\S+""")

        const val KEY_PROGRESS_LOG = "key_progress_log"
        const val UNIQUE_WORK_NAME = "pbs_backup_foreground_work"

        /**
         * Removes internal infrastructure details (repository string, host, token id) from
         * text that is rendered in the notification shade and therefore visible on the
         * lock screen of the device.
         */
        internal fun sanitizeForNotification(line: String): String =
            line.replace(REPOSITORY_PATTERN, REDACTED)
                .replace(URL_PATTERN, REDACTED)
    }
}

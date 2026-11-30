package dev.grubfx.pbs.android.client.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.grubfx.pbs.android.client.MainActivity
import dev.grubfx.pbs.android.client.R
import dev.grubfx.pbs.android.client.data.PbsConfigRepository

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
        val secretToken = inputData.getString("secretToken")?.takeIf { it.isNotBlank() }
            ?: savedConfig.secretToken
        val fingerprint = inputData.getString("fingerprint") ?: savedConfig.fingerprint
        val excludedFolders = inputData.getStringArray("excludedFolders")?.toSet()
            ?: savedConfig.userExcludedFolders

        val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager).run {
            newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PBSBackup::WakeLock").apply {
                acquire(60 * 60 * 1000L /* 60 minutes */)
            }
        }

        var lastExitLine = ""
        try {
            setForeground(createForegroundInfo(context.getString(R.string.notification_starting)))

            val config = PbsRunnerConfig(
                repository = repository,
                namespace = namespace,
                backupId = backupId,
                secretToken = secretToken,
                fingerprint = fingerprint,
                userExcludedFolders = excludedFolders,
            )

            val runner = PbsProcessRunner(context)
            runner.runBackup(config).collect { logLine ->
                setProgress(workDataOf(KEY_PROGRESS_LOG to logLine))
                if (logLine.startsWith("Process finished with exit code:")) {
                    lastExitLine = logLine
                }

                // Update notification text with live status
                val displayMsg = when {
                    logLine.startsWith("Upload directory") -> context.getString(R.string.notification_starting)
                    logLine.isNotBlank() -> logLine
                    else -> context.getString(R.string.notification_starting)
                }
                try {
                    notificationManager.notify(NOTIFICATION_ID, createNotification(displayMsg))
                } catch (_: Exception) {
                    // Suppress if notification is disabled by user
                }
            }

            return if (lastExitLine.endsWith(" 0")) {
                Result.success()
            } else {
                Result.failure()
            }
        } catch (_: Exception) {
            return Result.failure()
        } finally {
            if (wakeLock.isHeld) {
                wakeLock.release()
            }
        }
    }

    private fun createForegroundInfo(message: String): ForegroundInfo {
        createNotificationChannel()
        val notification = createNotification(message)
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun createNotification(message: String): Notification {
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
            .setSmallIcon(android.R.drawable.ic_menu_upload)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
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
        private const val CHANNEL_ID = "pbs_backup_channel"
        private const val NOTIFICATION_ID = 1001
        const val KEY_PROGRESS_LOG = "key_progress_log"
        const val UNIQUE_WORK_NAME = "pbs_backup_foreground_work"
    }
}

package at.pbs.androidclient.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters

class BackupForegroundWorker(
    private val context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override suspend fun doWork(): Result {
        val repository = inputData.getString("repository") ?: return Result.failure()
        val namespace = inputData.getString("namespace") ?: ""
        val backupId = inputData.getString("backupId") ?: "android-device"
        val secretToken = inputData.getString("secretToken") ?: ""
        val fingerprint = inputData.getString("fingerprint") ?: ""

        val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager).run {
            newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PBSBackup::WakeLock").apply {
                acquire(10 * 60 * 1000L /* 10 minutes */)
            }
        }

        try {
            setForeground(createForegroundInfo("Starting PBS Backup..."))

            val config = PbsRunnerConfig(
                repository = repository,
                namespace = namespace,
                backupId = backupId,
                secretToken = secretToken,
                fingerprint = fingerprint,
            )

            val runner = PbsProcessRunner(context)
            runner.runBackup(config).collect { logLine ->
                if (logLine.contains("%") || logLine.startsWith("Upload")) {
                    notificationManager.notify(NOTIFICATION_ID, createNotification(logLine))
                }
            }

            return Result.success()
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
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle("PBS Backup running")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_menu_upload)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "PBS Backup Operations",
            NotificationManager.IMPORTANCE_LOW,
        )
        notificationManager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "pbs_backup_channel"
        private const val NOTIFICATION_ID = 1001
    }
}

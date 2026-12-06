package dev.grubfx.pbs.android.client.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupForegroundWorkerTest {

    @Test
    fun sanitizeForNotification_redactsPbsRepositoryString() {
        val input = "Starting backup: user@pbs!my-token@100.64.0.10:main-store"
        val sanitized = BackupForegroundWorker.sanitizeForNotification(input)
        assertFalse(sanitized.contains("my-token"))
        assertFalse(sanitized.contains("100.64.0.10"))
        assertTrue(sanitized.contains("***"))
    }

    @Test
    fun sanitizeForNotification_redactsUrls() {
        val input = "Connecting to https://pbs.internal.example:8007/api2/json"
        val sanitized = BackupForegroundWorker.sanitizeForNotification(input)
        assertEquals("Connecting to ***", sanitized)
    }

    @Test
    fun sanitizeForNotification_keepsNormalProgressLines() {
        val input = "Uploaded 42 chunks (128 MiB)"
        assertEquals(input, BackupForegroundWorker.sanitizeForNotification(input))
    }
}

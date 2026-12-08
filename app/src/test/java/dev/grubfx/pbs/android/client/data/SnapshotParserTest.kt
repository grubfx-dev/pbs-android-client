package dev.grubfx.pbs.android.client.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotParserTest {

    @Test
    fun parseJson_parsesSnapshotsAndSortsNewestFirst() {
        val raw = """
            [
              {
                "backup-type": "host",
                "backup-id": "pixel-8-pro",
                "backup-time": 1700000000,
                "size": 1073741824,
                "protected": false,
                "files": [
                  { "filename": "storage.pxar.didx", "crypt-mode": "none", "size": 1073740000 },
                  { "filename": "index.json.blob", "crypt-mode": "none", "size": 1824 }
                ]
              },
              {
                "backup-type": "host",
                "backup-id": "tablet-s9",
                "backup-time": 1700500000,
                "size": 52428800,
                "protected": true,
                "comment": "Before OS update",
                "verification": { "state": "ok", "upid": "UPID:pbs:001" },
                "files": [
                  { "filename": "storage.pxar.didx", "crypt-mode": "encrypt", "size": 52428800 }
                ]
              }
            ]
        """.trimIndent()

        val result = SnapshotParser.parseJson(raw)
        assertEquals(2, result.size)

        val newest = result[0]
        assertEquals("host/tablet-s9", newest.group)
        assertEquals(1700500000L, newest.backupTimeSeconds)
        assertEquals(52428800L, newest.sizeBytes)
        assertEquals(SnapshotVerifyState.OK, newest.verifyState)
        assertTrue(newest.isProtected)
        assertTrue(newest.isEncrypted)
        assertEquals("Before OS update", newest.comment)
        assertEquals(listOf("storage.pxar"), newest.files)

        val older = result[1]
        assertEquals("host/pixel-8-pro", older.group)
        assertEquals(SnapshotVerifyState.NONE, older.verifyState)
        assertFalse(older.isProtected)
        assertFalse(older.isEncrypted)
        assertEquals(listOf("storage.pxar", "index.json"), older.files)
    }

    @Test
    fun parseJson_handlesLeadingWarningLinesAndEmptyArray() {
        val raw = "Warning: something on output\n[]"
        assertEquals(emptyList<PbsSnapshot>(), SnapshotParser.parseJson(raw))
    }

    @Test
    fun formatBytes_formatsHumanReadableUnits() {
        assertEquals("512 B", SnapshotParser.formatBytes(512))
        assertEquals("1.00 KiB", SnapshotParser.formatBytes(1024))
        assertEquals("2.50 MiB", SnapshotParser.formatBytes((2.5 * 1024 * 1024).toLong()))
        assertEquals("1.00 GiB", SnapshotParser.formatBytes(1024L * 1024L * 1024L))
    }
}

package dev.grubfx.pbs.android.client.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class SnapshotVerifyState {
    OK,
    FAILED,
    NONE,
}

data class PbsSnapshot(
    val backupType: String,
    val backupId: String,
    val backupTimeSeconds: Long,
    val sizeBytes: Long?,
    val files: List<String>,
    val verifyState: SnapshotVerifyState,
    val isProtected: Boolean,
    val isEncrypted: Boolean,
    val comment: String?,
) {
    val group: String
        get() = "$backupType/$backupId"

    val stableKey: String
        get() = "$backupType/$backupId/$backupTimeSeconds"
}

/**
 * Parses the JSON array emitted by `proxmox-backup-client snapshot list --output-format json`.
 */
object SnapshotParser {

    fun parseJson(rawOutput: String): List<PbsSnapshot> {
        val start = rawOutput.indexOf('[')
        val end = rawOutput.lastIndexOf(']')
        if (start == -1 || end == -1 || end < start) {
            return emptyList()
        }

        val array = JSONArray(rawOutput.substring(start, end + 1))
        val snapshots = ArrayList<PbsSnapshot>(array.length())

        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val backupType = item.optString("backup-type", "host").ifBlank { "host" }
            val backupId = item.optString("backup-id", "").ifBlank { continue }
            val backupTime = item.optLong("backup-time", -1L)
            if (backupTime < 0L) continue

            val sizeBytes = if (item.has("size") && !item.isNull("size")) {
                item.optLong("size", -1L).takeIf { it >= 0L }
            } else {
                null
            }

            val parsedFiles = mutableListOf<String>()
            var anyEncrypted = !item.optString("fingerprint", "").isNullOrBlank()
            val filesArray = item.optJSONArray("files")
            if (filesArray != null) {
                for (j in 0 until filesArray.length()) {
                    when (val entry = filesArray.opt(j)) {
                        is JSONObject -> {
                            val name = entry.optString("filename", "")
                            if (name.isNotBlank()) {
                                parsedFiles.add(formatDisplayFileName(name))
                            }
                            if (entry.optString("crypt-mode", "") == "encrypt") {
                                anyEncrypted = true
                            }
                        }

                        is String -> {
                            if (entry.isNotBlank()) {
                                parsedFiles.add(formatDisplayFileName(entry))
                            }
                        }
                    }
                }
            }

            val verifyObj = item.optJSONObject("verification")
            val verifyState = when (verifyObj?.optString("state", "")?.lowercase(Locale.ROOT)) {
                "ok" -> SnapshotVerifyState.OK
                "failed" -> SnapshotVerifyState.FAILED
                else -> SnapshotVerifyState.NONE
            }

            val isProtected = item.optBoolean("protected", false)
            val comment = item.optString("comment", "").trim().takeIf { it.isNotEmpty() }

            snapshots.add(
                PbsSnapshot(
                    backupType = backupType,
                    backupId = backupId,
                    backupTimeSeconds = backupTime,
                    sizeBytes = sizeBytes,
                    files = parsedFiles,
                    verifyState = verifyState,
                    isProtected = isProtected,
                    isEncrypted = anyEncrypted,
                    comment = comment,
                ),
            )
        }

        return snapshots.sortedByDescending { it.backupTimeSeconds }
    }

    /**
     * Strips PBS archive index/blob extensions for compact display
     * (e.g. `storage.pxar.didx` -> `storage.pxar`).
     */
    fun formatDisplayFileName(filename: String): String =
        filename
            .removeSuffix(".didx")
            .removeSuffix(".fidx")
            .removeSuffix(".blob")

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "0 B"
        val units = arrayOf("B", "KiB", "MiB", "GiB", "TiB")
        var value = bytes.toDouble()
        var unitIdx = 0
        while (value >= 1024.0 && unitIdx < units.lastIndex) {
            value /= 1024.0
            unitIdx++
        }
        return if (unitIdx == 0) {
            "$bytes B"
        } else {
            String.format(Locale.US, "%.2f %s", value, units[unitIdx])
        }
    }
}

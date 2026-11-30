package dev.grubfx.pbs.android.client.data

import java.io.File

object ExcludeGenerator {
    val MANDATORY_EXCLUDES = listOf(
        "/Android/data",
        "/Android/data/**",
        "/Android/obb",
        "/Android/obb/**",
        "/Android/sandbox",
        "/Android/sandbox/**",
        "/.thumbnails",
        "/.thumbnails/**",
        "**/Trash",
        "**/Trash/**",
        "**/.trashed-*",
    )

    fun getTopLevelDirectories(storageDir: File): List<String> {
        if (!storageDir.exists() || !storageDir.isDirectory) return emptyList()
        val result = mutableListOf<String>()

        // 1. Top-level directories directly under /storage/emulated/0 (excluding .hidden and Android)
        storageDir.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") && it.name != "Android" }
            ?.mapTo(result) { it.name }

        // 2. Media directories inside /storage/emulated/0/Android/media (e.g. Android/media/com.whatsapp, Android/media/org.telegram.messenger)
        val androidMediaDir = File(storageDir, "Android/media")
        if (androidMediaDir.exists() && androidMediaDir.isDirectory) {
            androidMediaDir.listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith(".") }
                ?.mapTo(result) { "Android/media/${it.name}" }
        }

        return result.sorted()
    }

    fun buildExcludeArgs(userExcludedFolders: Set<String>): List<String> {
        val args = mutableListOf<String>()

        MANDATORY_EXCLUDES.forEach { exclude ->
            args.add("--exclude")
            args.add(exclude)
        }

        userExcludedFolders.forEach { folderPath ->
            val cleanPath = sanitizeExcludePath(folderPath) ?: return@forEach
            args.add("--exclude")
            args.add("/$cleanPath")
            args.add("--exclude")
            args.add("/$cleanPath/**")
        }

        return args
    }

    /**
     * Normalizes a folder path for use as an exclude pattern.
     *
     * Returns null when the path is unsafe. Folder names come from the persisted preferences
     * and are therefore not fully trusted: traversal sequences and glob meta characters are
     * rejected so that a crafted name cannot exclude unrelated parts of the backup.
     */
    private fun sanitizeExcludePath(folderPath: String): String? {
        val cleanPath = folderPath.trim().trimStart('/').trimEnd('/')
        if (cleanPath.isEmpty()) return null
        if (cleanPath.contains("..")) return null
        if (cleanPath.contains('*') || cleanPath.contains('?') || cleanPath.contains('[')) return null
        if (cleanPath.contains('\\') || cleanPath.contains('\n') || cleanPath.contains('\r')) return null
        // Only allow simple relative paths made of directory names.
        if (!cleanPath.split('/').all { segment ->
            segment.isNotEmpty() && segment != "." && segment != ".." &&
                !segment.startsWith(".")
        }) {
            return null
        }
        return cleanPath
    }
}

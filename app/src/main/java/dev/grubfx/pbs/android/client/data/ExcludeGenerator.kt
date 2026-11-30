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
            val cleanPath = folderPath.trimStart('/')
            args.add("--exclude")
            args.add("/$cleanPath")
            args.add("--exclude")
            args.add("/$cleanPath/**")
        }

        return args
    }
}

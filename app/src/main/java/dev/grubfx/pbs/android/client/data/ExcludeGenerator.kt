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

    @Suppress("unused")
    fun getTopLevelDirectories(storageDir: File): List<String> {
        if (!storageDir.exists() || !storageDir.isDirectory) return emptyList()
        return storageDir.listFiles()
            ?.asSequence()
            ?.filter { it.isDirectory && (!it.name.startsWith(".")) && (it.name != "Android") }
            ?.map { it.name }
            ?.sorted()
            ?.toList() ?: emptyList()
    }

    fun buildExcludeArgs(userExcludedFolders: Set<String>): List<String> {
        val args = mutableListOf<String>()

        MANDATORY_EXCLUDES.forEach { exclude ->
            args.add("--exclude")
            args.add(exclude)
        }

        userExcludedFolders.forEach { folderName ->
            args.add("--exclude")
            args.add("/$folderName")
            args.add("--exclude")
            args.add("/$folderName/**")
        }

        return args
    }
}

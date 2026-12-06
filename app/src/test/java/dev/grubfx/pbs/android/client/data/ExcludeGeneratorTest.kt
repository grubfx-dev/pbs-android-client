package dev.grubfx.pbs.android.client.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExcludeGeneratorTest {

    @Test
    fun buildExcludeArgs_alwaysIncludesMandatoryExcludes() {
        val args = ExcludeGenerator.buildExcludeArgs(emptySet())
        assertEquals(ExcludeGenerator.MANDATORY_EXCLUDES.size * 2, args.size)
        assertTrue(args.contains("/Android/data"))
        assertTrue(args.contains("/Android/obb/**"))
    }

    @Test
    fun buildExcludeArgs_addsUserFoldersAndWildcards() {
        val args = ExcludeGenerator.buildExcludeArgs(setOf("Downloads", "Android/media/com.whatsapp"))
        assertTrue(args.contains("/Downloads"))
        assertTrue(args.contains("/Downloads/**"))
        assertTrue(args.contains("/Android/media/com.whatsapp"))
        assertTrue(args.contains("/Android/media/com.whatsapp/**"))
    }

    @Test
    fun buildExcludeArgs_rejectsUnsafePaths() {
        val unsafe = setOf(
            "",
            "   ",
            "../secret",
            "DCIM/..",
            "Downloads/*",
            "Photos?",
            "Music[0-9]",
            ".hidden",
            "dir/.hidden",
            "foo\\bar",
            "foo\nbar",
        )
        val args = ExcludeGenerator.buildExcludeArgs(unsafe)
        assertEquals(ExcludeGenerator.MANDATORY_EXCLUDES.size * 2, args.size)
        assertFalse(args.any { it.contains("secret") || it.contains("hidden") })
    }
}

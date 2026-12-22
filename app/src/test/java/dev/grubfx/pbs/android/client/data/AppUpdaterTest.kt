package dev.grubfx.pbs.android.client.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun isNewerVersion_comparesSemverCorrectly() {
        assertTrue(AppUpdater.isNewerVersion("0.8.0", "0.7.0"))
        assertTrue(AppUpdater.isNewerVersion("v1.0.0", "0.9.9"))
        assertTrue(AppUpdater.isNewerVersion("0.7.1", "0.7.0-dev.12"))
        assertFalse(AppUpdater.isNewerVersion("0.7.0", "0.7.0"))
        assertFalse(AppUpdater.isNewerVersion("0.6.1", "0.7.0"))
        assertFalse(AppUpdater.isNewerVersion("invalid", "0.7.0"))
    }

    @Test
    fun parseLatestReleaseJson_extractsReleaseAndApkAsset() {
        val json = """
            {
              "tag_name": "0.8.0",
              "html_url": "https://github.com/grubfx-dev/pbs-android-client/releases/tag/0.8.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "app-release.apk",
                  "size": 19500000,
                  "browser_download_url": "https://github.com/grubfx-dev/pbs-android-client/releases/download/0.8.0/app-release.apk"
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdater.parseLatestReleaseJson(json)
        assertNotNull(release)
        assertEquals("0.8.0", release!!.version)
        assertEquals(
            "https://github.com/grubfx-dev/pbs-android-client/releases/tag/0.8.0",
            release.htmlUrl,
        )
        assertEquals(
            "https://github.com/grubfx-dev/pbs-android-client/releases/download/0.8.0/app-release.apk",
            release.apkDownloadUrl,
        )
        assertEquals(19500000L, release.apkSizeBytes)
    }

    @Test
    fun parseLatestReleaseJson_ignoresPrereleasesAndUntrustedUrls() {
        val prereleaseJson = """
            {
              "tag_name": "0.8.0-rc.1",
              "html_url": "https://github.com/grubfx-dev/pbs-android-client/releases/tag/0.8.0-rc.1",
              "draft": false,
              "prerelease": true,
              "assets": []
            }
        """.trimIndent()
        assertNull(AppUpdater.parseLatestReleaseJson(prereleaseJson))

        val untrustedApkJson = """
            {
              "tag_name": "0.8.0",
              "html_url": "https://github.com/grubfx-dev/pbs-android-client/releases/tag/0.8.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "app-release.apk",
                  "size": 1000,
                  "browser_download_url": "https://evil.example.com/app-release.apk"
                }
              ]
            }
        """.trimIndent()
        val parsed = AppUpdater.parseLatestReleaseJson(untrustedApkJson)
        assertNotNull(parsed)
        assertNull(parsed!!.apkDownloadUrl)
    }
}

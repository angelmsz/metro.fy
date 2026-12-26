package com.metrolist.android.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {
    @Test
    fun prefersMetroFyApkOverOtherReleaseAssets() {
        val release =
            release(
                assets =
                    listOf(
                        asset("Metrolist.apk"),
                        asset("androidApp-release.apk"),
                        asset("Metro.fy.apk"),
                    ),
            )

        assertEquals("Metro.fy.apk", release.apk?.name)
    }

    @Test
    fun fallsBackToMetrolistApkWhenMetroFyApkIsAbsent() {
        val release =
            release(
                assets =
                    listOf(
                        asset("androidApp-release.apk"),
                        asset("Metrolist.apk"),
                    ),
            )

        assertEquals("Metrolist.apk", release.apk?.name)
    }

    @Test
    fun rejectsDebugAndUnsignedApkAssets() {
        val release =
            release(
                assets =
                    listOf(
                        asset("Metro.fy-debug.apk"),
                        asset("Metrolist-unsigned.apk"),
                    ),
            )

        assertNull(release.apk)
    }

    @Test
    fun handlesGitHub404AsNoReleases() {
        val releases = AppUpdateManager.parseReleasesResponse(404, """{"message":"Not Found"}""")

        assertTrue(releases.isEmpty())
    }

    @Test
    fun failsOnUnexpectedGitHubStatus() {
        assertThrows(IllegalStateException::class.java) {
            AppUpdateManager.parseReleasesResponse(500, """{"message":"Server Error"}""")
        }
    }

    @Test
    fun parsesReleasesResponseWithMetroFyApk() {
        val body =
            """
            [
              {
                "tag_name": "v2.0.0",
                "html_url": "https://example.invalid/releases/v2.0.0",
                "assets": [
                  {
                    "name": "Metro.fy.apk",
                    "state": "uploaded",
                    "size": 12345,
                    "browser_download_url": "https://example.invalid/download/Metro.fy.apk"
                  }
                ]
              }
            ]
            """.trimIndent()

        val releases = AppUpdateManager.parseReleasesResponse(200, body)

        assertEquals(1, releases.size)
        val release = releases.single()
        assertEquals("2.0.0", release.version)
        assertNotNull(release.apk)
        assertEquals("Metro.fy.apk", release.apk?.name)
    }

    private fun release(assets: List<GitHubReleaseAsset>) =
        GitHubRelease(
            tagName = "v1.2.3",
            htmlUrl = "https://example.invalid/releases/v1.2.3",
            assets = assets,
        )

    private fun asset(name: String) =
        GitHubReleaseAsset(
            name = name,
            state = "uploaded",
            size = 1L,
            downloadUrl = "https://example.invalid/download/$name",
        )
}

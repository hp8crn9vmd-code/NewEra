package com.headswap.desk.update

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateLogicTest {
    // Use the published naming convention, with the companion first as in a multi-APK release.
    private val owner = "https://github.com/hp8crn9vmd-code/NewEra"
    private fun desktop(v: String) = "NewEra-$v-com.newera.app.apk"
    private fun release(v: String, vararg files: String, draft: Boolean = false, repo: String = owner) =
        JSONObject().put("tag_name", "v$v").put("draft", draft).put("prerelease", true).put("assets",
            JSONArray().apply { files.forEach { name ->
                put(JSONObject().put("name", name).put("state", "uploaded")
                    .put("browser_download_url", "$repo/releases/download/v$v/$name"))
            } })

    private fun page(vararg items: JSONObject) = JSONArray(items.toList())

    @Test fun selectsOnlyNewEraAssetFromOwnPrerelease() {
        assertEquals("https://api.github.com/repos/hp8crn9vmd-code/NewEra/releases", UpdateLogic.API_RELEASES)
        val rel = UpdateLogic.newestInPage(page(release("0.0.1", "DriveDeck-HeadSwap-0.6.7-code263.apk",
            "headswap-0.0.1.apk", "SHA256SUMS.txt", desktop("0.0.1"))))!!
        assertEquals("0.0.1", rel.version)
        assertEquals("$owner/releases/download/v0.0.1/${desktop("0.0.1")}", rel.apkUrl)
    }

    @Test fun neverOffersLoneOtherOrMismatchedApk() {
        assertNull(UpdateLogic.newestInPage(page(
            release("0.0.1", "DriveDeck-HeadSwap-0.6.7-code263.apk"),
            release("3.0.0", "headswap-3.0.0.apk"),
            release("0.6.13", "HeadSwap-Desktop-0.6.13.apk"),
            release("0.0.27", "NewEra-0.0.27.apk"),
            release("0.0.28", "NewEra-0.0.28-com.headswap.desk.apk"),
            release("0.0.2", desktop("0.0.1")),
            release("0.0.1", desktop("0.0.1"), repo = "https://github.com/SadykovIV/headswap_desk"),
        )))
    }

    @Test fun emulatorReleaseIsNeverAnUpdate() {
        val file = "NewEra-Emulator-9.0.0.apk"
        val asset = JSONObject().put("name", file).put("state", "uploaded")
            .put("browser_download_url", "$owner/releases/download/emulator-v9.0.0/$file")
        val emulator = JSONObject().put("tag_name", "emulator-v9.0.0").put("draft", false).put("prerelease", false)
            .put("assets", JSONArray().put(asset))
        assertNull(UpdateLogic.newestInPage(page(emulator)))
        assertEquals("0.0.40", UpdateLogic.newestInPage(page(emulator, release("0.0.40", desktop("0.0.40"))))?.version)
    }

    @Test fun savedReleaseIsRestoredWithItsExactUrl() {
        val rel = UpdateLogic.newestInPage(page(release("0.0.1", desktop("0.0.1")).put("prerelease", false)))!!
        val restored = UpdateLogic.Release.fromTag(rel.tag, rel.apkName)!!
        assertEquals("$owner/releases/download/v0.0.1/${desktop("0.0.1")}", restored.apkUrl)
        assertEquals(desktop("0.0.1"), UpdateLogic.Release.fromTag("v0.0.1")?.apkName)
        assertNull(UpdateLogic.Release.fromTag("v0.0.1", "NewEra-0.0.0.apk"))
        assertNull(UpdateLogic.Release.fromTag("v0.0.1", "HeadSwap-Desktop-0.0.1.apk"))
    }

    @Test fun thePageOfTheLatestReleaseNamesItWhenTheListIsRefused() {
        assertEquals("$owner/releases/download/v0.0.50/${desktop("0.0.50")}", UpdateLogic.releaseAt("$owner/releases/tag/v0.0.50")?.apkUrl)
        assertNull(UpdateLogic.releaseAt("$owner/releases/tag/emulator-v1.0.0"))
        assertNull(UpdateLogic.releaseAt("https://github.com/SadykovIV/headswap_desk/releases/tag/v0.0.50"))
        assertNull(UpdateLogic.releaseAt("$owner/releases"))
        assertNull(UpdateLogic.releaseAt(null))
    }

    @Test fun aFailureIsExplainedInPlainWords() {
        assertTrue("too many questions" in Updater.reason(GitHubAnswer(403)))
        assertTrue("503" in Updater.reason(GitHubAnswer(503)))
        assertEquals("no internet connection.", Updater.reason(java.net.UnknownHostException("api.github.com")))
        assertTrue("storage" in Updater.reason(java.io.IOException("write failed: ENOSPC (No space left on device)")))
        assertTrue("interrupted" in Updater.reason(java.net.SocketException("Software caused connection abort")))
        assertTrue("date" in Updater.reason(javax.net.ssl.SSLHandshakeException("Chain validation failed")))
    }

    @Test fun untrustedUrlIsNotOffered() {
        val release = release("0.0.2", desktop("0.0.2"))
        release.getJSONArray("assets").getJSONObject(0).put("browser_download_url", "$owner/releases/download/v0.0.1/${desktop("0.0.1")}")
        assertNull(UpdateLogic.newestInPage(page(release)))
    }

    @Test fun checksTagAndAssetStateBeforeOfferingDownload() {
        assertNull(UpdateLogic.Release.fromTag("v0.2.14/../../other"))
        assertNull(UpdateLogic.Release.fromTag("v0.2.14-beta3"))
        val incomplete = release("0.2.14", desktop("0.2.14"))
        incomplete.getJSONArray("assets").getJSONObject(0).put("state", "starter")
        assertNull(UpdateLogic.newestInPage(page(incomplete)))
    }

    @Test fun ordersNumericallyAcrossPagesIgnoringDraftsAndNonDesktopReleases() {
        val first = UpdateLogic.newestInPage(page(release("0.2.99", desktop("0.2.99"), draft = true),
            release("0.3.1", "DriveDeck.apk"), release("0.2.9", desktop("0.2.9"))))
        val second = UpdateLogic.newestInPage(page(release("0.2.13", desktop("0.2.13")),
            release("0.2.8", desktop("0.2.8"))), first)
        assertEquals("0.2.13", second?.version)
        assertEquals("0.2.13", UpdateLogic.newestInPage(JSONArray(), second)?.version)
    }

    @Test fun comparesInstalledDesktopVersionWithoutExperimentalSuffix() {
        assertFalse(UpdateLogic.isNewer("0.2.13", "0.2.13-desktop-experimental"))
        assertTrue(UpdateLogic.isNewer("0.2.14", "0.2.13-desktop-experimental"))
        assertFalse(UpdateLogic.isNewer("0.2.9", "0.2.13-desktop-experimental"))
        assertFalse(UpdateLogic.isNewer("latest", "0.2.13"))
        assertFalse(UpdateLogic.isNewer("0.2.13", "?"))
    }

    @Test fun optOutAndCheckIntervals() {
        val now = 100 * 3600_000L
        assertFalse(UpdateLogic.shouldCheck(false, 0, now))
        assertTrue(UpdateLogic.shouldCheck(true, 0, now))
        assertFalse(UpdateLogic.shouldCheck(true, now, now + UpdateLogic.CHECK_INTERVAL_MS - 1))
        assertTrue(UpdateLogic.shouldCheck(true, now, now + UpdateLogic.CHECK_INTERVAL_MS))
        assertTrue(UpdateLogic.shouldCheck(true, now, now - 1))
        val retry = now - UpdateLogic.CHECK_INTERVAL_MS + UpdateLogic.RETRY_MS
        assertFalse(UpdateLogic.shouldCheck(true, retry, now + UpdateLogic.RETRY_MS - 1))
        assertTrue(UpdateLogic.shouldCheck(true, retry, now + UpdateLogic.RETRY_MS))
    }

    @Test fun keepsTheDescriptionAndTheSizeOfTheRelease() {
        val item = release("0.0.47", desktop("0.0.47")).put("body", "- **Sound:** better")
        item.getJSONArray("assets").getJSONObject(0).put("size", 17_543_366)
        val rel = UpdateLogic.newestInPage(page(item, release("0.0.46", desktop("0.0.46")).put("body", JSONObject.NULL)))!!
        assertEquals("- **Sound:** better", rel.notes)
        assertEquals("17 MB", UpdateLogic.megabytes(rel.bytes))
        assertEquals("", UpdateLogic.newestInPage(page(release("0.0.46", desktop("0.0.46")).put("body", JSONObject.NULL)))!!.notes)
        assertEquals("- **Sound:** better", UpdateLogic.notesOf(page(item), "0.0.47"))
        assertNull(UpdateLogic.notesOf(page(item), "0.0.46"))
    }

    @Test fun readsTheListOfARelease() {
        val notes = "# NewEra 0.0.47 — title\n\nAn introduction.\n\n- **Sound:** all apps\n  play in the **car**.\n* See `Settings` and [help](https://example.com).\n- **No name.** Text\n"
        assertEquals(listOf(UpdateLogic.Note("Sound", "All apps play in the car."), UpdateLogic.Note("", "See Settings and help."),
            UpdateLogic.Note("No name", "Text")), UpdateLogic.whatsNew(notes))
        assertEquals(emptyList<UpdateLogic.Note>(), UpdateLogic.whatsNew(""))
    }

    @Test fun saysHowLongAgo() {
        val minute = 60_000L
        assertEquals("just now", UpdateLogic.ago(5_000, 40_000))
        assertEquals("1 minute ago", UpdateLogic.ago(0, minute))
        assertEquals("3 hours ago", UpdateLogic.ago(0, 200 * minute))
        assertEquals("2 days ago", UpdateLogic.ago(0, 50 * 60 * minute))
        assertEquals("a clock that was set back", "just now", UpdateLogic.ago(10 * minute, 0))
    }
}

package com.headswap.desk.update

import com.headswap.desk.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SelfUpdateTest {
    @get:Rule val folder = TemporaryFolder()
    private val sha = "a".repeat(64)

    @Test fun findsTheChecksumForTheReleaseApk() {
        assertEquals(sha, SelfUpdate.checksumFor("$sha  NewEra-0.0.3.apk\n", "NewEra-0.0.3.apk"))
        assertEquals(sha, SelfUpdate.checksumFor("${sha.uppercase()} *NewEra-0.0.3.apk", "NewEra-0.0.3.apk"))
    }

    @Test fun ignoresOtherFilesAndMalformedLines() {
        assertNull(SelfUpdate.checksumFor("$sha  NewEra-0.0.2.apk\n", "NewEra-0.0.3.apk"))
        assertNull(SelfUpdate.checksumFor("abc  NewEra-0.0.3.apk\n", "NewEra-0.0.3.apk"))
        assertNull(SelfUpdate.checksumFor("", "NewEra-0.0.3.apk"))
    }

    @Test fun checksumUrlUsesTheReleaseTag() {
        val rel = UpdateLogic.Release.fromTag("v0.0.3")!!
        assertEquals("https://github.com/hp8crn9vmd-code/NewEra/releases/download/v0.0.3/SHA256SUMS.txt", SelfUpdate.sumsUrl(rel))
    }

    /** An update can be 200 MB; the file of an installed one stayed until some later update was prepared. */
    @Test fun finishedAndBrokenDownloadsAreRemovedAndAWaitingUpdateStays() {
        val started = 1_800_000_000_000L
        val cache = folder.newFolder("cache")
        val verified = folder.newFolder("cache", "verified-components")
        fun file(dir: File, name: String, at: Long = started - 60_000) = File(dir, name).apply { writeText("apk"); setLastModified(at) }
        val broken = file(cache, "newera-123.apk")
        val running = file(cache, "newera-456.apk", at = started + 1_000)
        val foreign = file(cache, "picture.apk")
        val installed = file(verified, "a.apk")
        val waiting = file(verified, "b.apk")
        val unreadable = file(verified, "c.apk")
        val versions = mapOf("a.apk" to BuildConfig.VERSION_CODE.toLong(), "b.apk" to BuildConfig.VERSION_CODE + 1L)
        assertEquals(3, SelfUpdate.cleanUp(cache, verified, started) { versions[it.name] })
        assertEquals(listOf(false, true, true, false, true, false),
            listOf(broken, running, foreign, installed, waiting, unreadable).map(File::exists))
    }

    @Test fun nothingToCleanUpIsNotAnError() {
        val missing = File(folder.root, "missing")
        assertEquals(0, SelfUpdate.cleanUp(missing, missing, 1) { 1 })
    }
}

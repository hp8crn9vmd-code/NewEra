package com.headswap.desk.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SelfUpdateTest {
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
}

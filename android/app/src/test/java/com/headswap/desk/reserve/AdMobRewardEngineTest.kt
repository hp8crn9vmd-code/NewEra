package com.headswap.desk.reserve

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AdMobRewardEngineTest {
    @Test fun liveUnitOnlyInProductionBuilds() {
        assertEquals("ca-app-pub-3607960472847022/7531375076", AdMobRewardEngine.unit(true))
        assertEquals("ca-app-pub-3940256099942544/5224354917", AdMobRewardEngine.unit(false))
    }

    @Test fun manifestAppIdBelongsToTheSamePublisher() {
        // A missing or malformed app ID crashes the app at start.
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val appId = Regex("ca-app-pub-(\\d{16})~\\d{10}").find(manifest)
        assertEquals(Regex("ca-app-pub-(\\d{16})/").find(AdMobRewardEngine.PRODUCTION_UNIT)?.groupValues?.get(1),
            appId?.groupValues?.get(1))
    }

    @Test fun errorsAreNamedAndRedacted() {
        assertEquals("No video · NO_FILL (3) · AdMob says: No fill.", AdMobRewardEngine.describe(3, "No fill."))
        assertEquals("No video · NETWORK (2)", AdMobRewardEngine.describe(2, null))
        assertTrue(AdMobRewardEngine.consentError(3, null).contains("not set up in AdMob"))
        assertFalse(AdMobRewardEngine.consentError(1, "see https://example.com/a").contains("example.com"))
    }
}

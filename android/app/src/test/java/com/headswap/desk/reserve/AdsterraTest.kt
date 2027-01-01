package com.headswap.desk.reserve

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdsterraTest {
    @Test fun onlyATapOnThePageLeadsToTheBrowser() {
        assertTrue(WebBannerPolicy.leaves("https", gesture = true, tapped = true))
        assertTrue(WebBannerPolicy.leaves("http", gesture = true, tapped = true))
        assertFalse("a page that moves by itself", WebBannerPolicy.leaves("https", gesture = false, tapped = true))
        assertFalse("no finger was there", WebBannerPolicy.leaves("https", gesture = true, tapped = false))
        for (scheme in listOf("intent", "market", "file", "content", "javascript", "tel", "sms", null))
            assertFalse("$scheme", WebBannerPolicy.leaves(scheme, gesture = true, tapped = true))
    }

    @Test fun aTestNeverAsksForAnAd() {
        for (emulator in listOf("ranchu", "goldfish", "robolectric")) assertFalse(emulator, Adsterra.offered(emulator))
        for (phone in listOf("qcom", "s5e9945", "mt6989", "tensor")) assertTrue(phone, Adsterra.offered(phone))
    }

    @Test fun adsterraIsForTheTimeWithoutABannerOfTheService() {
        assertTrue(BannerPolicy.spare(ready = true, banner = Banner.NONE, video = Video.READY))
        assertTrue("the service did not start at all", BannerPolicy.spare(ready = false, banner = Banner.IDLE, video = Video.NONE))
        for (banner in Banner.entries - Banner.NONE) assertFalse("$banner", BannerPolicy.spare(ready = true, banner = banner, video = Video.NONE))
        for (video in Video.entries - Video.NONE) assertFalse("$video", BannerPolicy.spare(ready = false, banner = Banner.NONE, video = video))
        assertTrue("Adsterra is not asked again and again", BannerPolicy.SPARE_MS >= 5 * 60_000L)
    }

    @Test fun thePageHoldsTheCodeOfTheDashboardAndNothingElse() {
        assertEquals(1, Regex("<script>").findAll(Adsterra.page).count())
        assertEquals(listOf("https://bauval.org/22/3a710467dd4ebbe387fd94ca39d6f850"), Regex("src=\"([^\"]+)\"").findAll(Adsterra.page).map { it.groupValues[1] }.toList())
        assertTrue("'height':50,'width':320" in Adsterra.page)
    }

    /** What the code of others could call in NewEra would be an open door to everything that the activation allows. */
    @Test fun noPageReachesIntoNewEra() {
        val sources = File("src/main/java").walkTopDown().filter { it.extension == "kt" || it.extension == "java" }.toList()
        assertEquals(emptyList<String>(), sources.filter { "addJavascriptInterface" in it.readText() || "addWebMessageListener" in it.readText() }.map(File::getName))
        val banner = File("src/main/java/com/headswap/desk/reserve/WebBanner.kt").readText()
        for (shut in listOf("allowFileAccess = false", "allowContentAccess = false", "setGeolocationEnabled(false)", "request.deny()")) assertTrue(shut, shut in banner)
    }
}

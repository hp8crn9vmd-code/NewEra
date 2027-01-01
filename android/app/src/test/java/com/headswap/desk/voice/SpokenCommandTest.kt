package com.headswap.desk.voice

import com.headswap.desk.voice.SpokenCommand.Act
import org.junit.Assert.*
import org.junit.Test

class SpokenCommandTest {
    private val apps = listOf(listOf("Google Maps", "خرائط Google"), listOf("YouTube", "يوتيوب"), listOf("YouTube Music"), listOf("WhatsApp", "واتساب"),
        listOf("Spotify", "سبوتيفاي"), listOf("Phone", "الهاتف")).map { SpokenApp.Name(it.first(), it) }
    private fun of(words: String) = SpokenCommand.of(words, apps)

    @Test fun theScreenAndTheMusicFollowTheVoice() {
        for ((words, act) in mapOf("Go back" to Act.BACK, "ارجع" to Act.BACK, "Close the app" to Act.CLOSE, "أغلق التطبيق" to Act.CLOSE,
            "سكّر التطبيق" to Act.CLOSE, "home screen" to Act.HOME, "الشاشة الرئيسية" to Act.HOME, "show all apps" to Act.APPS,
            "افتح التطبيقات" to Act.APPS, "Next song." to Act.NEXT, "الأغنية التالية" to Act.NEXT, "previous" to Act.PREVIOUS,
            "pause" to Act.PAUSE, "وقّف الموسيقى" to Act.PAUSE, "play music" to Act.PLAY, "شغّل الموسيقى" to Act.PLAY))
            assertEquals(words, act, of(words))
    }

    @Test fun anAppOpensAndIsSearched() {
        assertEquals(SpokenCommand.Open("WhatsApp"), of("open WhatsApp"))
        assertEquals(SpokenCommand.Open("YouTube"), of("افتح يوتيوب"))
        assertEquals(SpokenCommand.Search("YouTube", "Fairuz"), of("play Fairuz on YouTube"))
        assertEquals(SpokenCommand.Search("YouTube", "فيروز نسم علينا"), of("شغّل فيروز نسم علينا على يوتيوب"))
        assertEquals(SpokenCommand.Search("Spotify", "love in the dark"), of("search for love in the dark in Spotify"))
        assertEquals(SpokenCommand.Search("YouTube Music", "jazz"), of("play jazz on YouTube music"))
        assertEquals(SpokenCommand.Search("YouTube", "مباراة اليوم"), of("ابحث عن مباراة اليوم في يوتيوب"))
    }

    @Test fun aPlaceIsForTheMap() {
        assertEquals(SpokenCommand.Route("the airport"), of("take me to the airport"))
        assertEquals(SpokenCommand.Route("Queen Alia Airport"), of("Navigate to Queen Alia Airport"))
        assertEquals(SpokenCommand.Route("المطار"), of("خذني للمطار"))
        assertEquals(SpokenCommand.Route("المطار"), of("خذني إلى المطار"))
        assertEquals(SpokenCommand.Route("شارع مكة"), of("الطريق إلى شارع مكة"))
    }

    /** They are written into the app on the screen. */
    @Test fun otherWordsAreNoCommand() {
        for (words in listOf("", "home", "go home", "coffee near me", "مطعم قريب", "play Fairuz", "search for a café", "open the door",
            "next exit", "take me to", "واتساب", "play something on television", "back pain exercises"))
            assertNull(words, of(words))
    }

    @Test fun aSearchNeedsNoWordsAroundIt() {
        assertEquals("a café", SpokenCommand.subject("Search for a café"))
        assertEquals("مطعم قريب", SpokenCommand.subject("ابحث عن مطعم قريب"))
        assertEquals("مطعم قريب", SpokenCommand.subject("ابحث لي عن مطعم قريب"))
        assertEquals("search engines", SpokenCommand.subject("search engines"))
        assertEquals("ابحث عن", SpokenCommand.subject("ابحث عن"))
    }

    @Test fun aNameMakesItAWordForNewEra() {
        assertEquals("open WhatsApp", SpokenCommand.addressed("NewEra, open WhatsApp"))
        assertEquals("open WhatsApp", SpokenCommand.addressed("Hey new era open WhatsApp"))
        assertEquals("ارجع", SpokenCommand.addressed("يا نيو إيرا ارجع"))
        assertNull(SpokenCommand.addressed("a new era begins"))
        assertNull(SpokenCommand.addressed("new era"))
        assertTrue(SpokenCommand.send("Send") && SpokenCommand.send("أرسل الرسالة") && !SpokenCommand.send("send me the address"))
    }
}

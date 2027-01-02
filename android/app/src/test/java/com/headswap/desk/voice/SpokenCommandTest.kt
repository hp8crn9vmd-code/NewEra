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
        assertEquals(SpokenCommand.Route("الجامعة"), of("اذهب إلى الجامعة"))
    }

    @Test fun anAppOpensAndSearchesInOneSentence() {
        assertEquals(SpokenCommand.Search("YouTube", "Fairuz"), of("open YouTube and play Fairuz"))
        assertEquals(SpokenCommand.Search("Spotify", "jazz"), of("Open Spotify then search for jazz"))
        assertEquals(SpokenCommand.Search("YouTube", "فيروز"), of("افتح يوتيوب وابحث عن فيروز"))
        assertEquals(SpokenCommand.Search("YouTube", "أغاني فيروز"), of("افتح يوتيوب وشغّل أغاني فيروز"))
        assertEquals(SpokenCommand.Search("Google Maps", "أقرب محطة"), of("افتح خرائط جوجل و ابحث عن أقرب محطة"))
        for (words in listOf("open the door and play music", "open YouTube and", "افتح يوتيوب واحد", "salt and search for pepper")) assertNull(words, of(words))
    }

    /** NewEra opens the phone app at the name. Nobody is called before the driver taps. */
    @Test fun aPersonIsLookedUpInThePhoneApp() {
        assertEquals(SpokenCommand.Call("Ahmed"), of("call Ahmed"))
        assertEquals(SpokenCommand.Call("أحمد"), of("اتصل بأحمد"))
        assertEquals(SpokenCommand.Call("بدر"), of("اتصل ببدر"))
        assertEquals(SpokenCommand.Call("البيت"), of("اتصل بالبيت"))
        assertEquals(SpokenCommand.Call("بدر"), of("اتصل على بدر"))
        for (words in listOf("call", "Call of Duty", "call me maybe", "اتصل الآن", "اتصل")) assertNull(words, of(words))
    }

    @Test fun whatToPlayIsKnownWithoutAnApp() {
        assertEquals("Fairuz", SpokenCommand.song("play Fairuz"))
        assertEquals("فيروز", SpokenCommand.song("شغّل فيروز"))
        for (words in listOf("play", "player one", "watch the news", "مطعم")) assertNull(words, SpokenCommand.song(words))
        assertEquals("فيروز", SpokenCommand.subject("شغّل فيروز"))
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

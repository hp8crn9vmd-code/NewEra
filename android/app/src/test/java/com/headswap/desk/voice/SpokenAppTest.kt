package com.headswap.desk.voice

import org.junit.Assert.*
import org.junit.Test

class SpokenAppTest {
    private val apps = listOf(listOf("Google Maps", "خرائط Google"), listOf("YouTube", "يوتيوب"), listOf("YouTube Music"), listOf("WhatsApp", "واتساب"),
        listOf("Phone", "الهاتف"), listOf("Google Play Store", "متجر Google Play"), listOf("Play Books"), listOf("Radio"), listOf("Telegram", "تيليجرام"))
        .map { SpokenApp.Name(it.first(), it) }
    private fun find(words: String) = SpokenApp.find(words, apps)

    @Test fun anAppIsKnownByBothNames() {
        for ((words, app) in mapOf("YouTube" to "YouTube", "you tube" to "YouTube", "يوتيوب" to "YouTube", "Open WhatsApp" to "WhatsApp",
            "افتح واتساب" to "WhatsApp", "افتح تطبيق تيليجرام" to "Telegram", "maps" to "Google Maps", "open google maps please" to "Google Maps",
            "شغل الهاتف" to "Phone", "youtube music" to "YouTube Music", "play books" to "Play Books"))
            assertEquals(words, app, find(words))
    }

    @Test fun aSentenceIsSomethingToSearchFor() {
        for (words in listOf("مطعم قريب من هنا", "radio station near me", "", "open", "go")) assertNull(words, find(words))
    }

    @Test fun overAnOpenAppOnlyAClearCommandCounts() {
        fun command(words: String) = SpokenApp.command(words, apps)
        assertEquals("WhatsApp", command("open WhatsApp"))
        assertEquals("WhatsApp", command("افتح واتساب"))
        assertEquals("YouTube", command("open you tube please"))
        for (words in listOf("WhatsApp", "واتساب", "open WhatsApp and call home", "play books", "open", "go to the airport", "maps"))
            assertNull(words, command(words))
    }

    @Test fun severalAnswersOpenNothing() { assertNull(find("open google")) }

    @Test fun theDriverSpeaksTheLanguagesOfThePhone() {
        assertEquals(listOf("en-US", "ar-SA"), VoiceLanguage.spoken("", listOf("en-US", "ar-SA", "en-US")))
        assertEquals(listOf("ar-EG"), VoiceLanguage.spoken("ar-EG", listOf("en-US")))
        assertEquals(listOf("en-US"), VoiceLanguage.spoken("", emptyList()))
        assertEquals("en-US", VoiceLanguage.offered(listOf("en-US")).first())
        assertEquals(1, VoiceLanguage.offered(listOf("ar-SA")).count { it == "ar-SA" })
        assertEquals("Arabic (Saudi Arabia)", VoiceLanguage.name("ar-SA"))
    }
}

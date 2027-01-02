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
        assertEquals("the keyboard tells the second language", listOf("en-US", "ar-SA"), VoiceLanguage.spoken("", listOf("en-US"), listOf("en-GB", "ar", "zz")))
        assertEquals(listOf("en-US", "ar-JO"), VoiceLanguage.spoken("", listOf("en-US"), listOf("ar-JO", "ar-EG")))
        assertEquals(listOf("ar-EG"), VoiceLanguage.spoken("ar-EG", listOf("en-US"), listOf("fr")))
        assertEquals(1, VoiceLanguage.offered(listOf("ar-SA")).count { it == "ar-SA" })
        assertEquals("Arabic (Saudi Arabia)", VoiceLanguage.name("ar-SA"))
    }

    /** Most apps carry their Latin name on an Arabic phone too, and the speech service writes what it hears in Arabic. */
    private val latin = listOf("YouTube", "YouTube Music", "WhatsApp", "WhatsApp Business", "Instagram", "Facebook", "Messenger", "Telegram", "Spotify",
        "Netflix", "TikTok", "Snapchat", "Waze", "Chrome", "Careem", "Uber", "Shahid", "Anghami", "Gmail", "Zoom", "X", "Google Maps", "Google Play Store",
        "Viber", "Talabat", "Amazon Shopping", "SoundCloud", "Radio", "Camera").map { SpokenApp.Name(it, listOf(it)) }

    @Test fun anArabicWordFindsALatinName() {
        for ((words, app) in mapOf("يوتيوب" to "YouTube", "يوتوب" to "YouTube", "اليوتيوب" to "YouTube", "يوتيوب ميوزك" to "YouTube Music",
            "واتساب" to "WhatsApp", "واتس اب" to "WhatsApp", "واتس آب" to "WhatsApp", "الواتس" to "WhatsApp", "الواتساب" to "WhatsApp", "واتساب بزنس" to "WhatsApp Business",
            "انستجرام" to "Instagram", "انستغرام" to "Instagram", "انستقرام" to "Instagram", "إنستا" to "Instagram", "فيسبوك" to "Facebook", "فيس بوك" to "Facebook",
            "ماسنجر" to "Messenger", "تيليجرام" to "Telegram", "تلغرام" to "Telegram", "تليقرام" to "Telegram", "سبوتيفاي" to "Spotify", "نتفلكس" to "Netflix",
            "نتفليكس" to "Netflix", "تيك توك" to "TikTok", "سناب شات" to "Snapchat", "سناب" to "Snapchat", "ويز" to "Waze", "كروم" to "Chrome", "كريم" to "Careem",
            "أوبر" to "Uber", "شاهد" to "Shahid", "أنغامي" to "Anghami", "جيميل" to "Gmail", "زوم" to "Zoom", "إكس" to "X", "جوجل مابس" to "Google Maps",
            "قوقل مابس" to "Google Maps", "فايبر" to "Viber", "طلبات" to "Talabat", "ساوند كلاود" to "SoundCloud", "راديو" to "Radio", "الكاميرا" to "Camera")) {
            assertEquals(words, app, SpokenApp.find("افتح $words", latin))
            assertEquals("over an open app: $words", app, SpokenApp.command("افتح $words", latin))
        }
        assertEquals("YouTube", SpokenApp.find("افتح لي يوتيوب", latin))
        assertEquals("YouTube", SpokenApp.find("يوتيوب", latin))
        assertEquals("Instagram", SpokenApp.find("insta", latin))
        assertEquals("YouTube", SpokenCommand.of("شغل فيروز على يوتيوب", latin).let { (it as SpokenCommand.Search).app })
    }

    @Test fun wordsThatOnlyResembleANameOpenNothing() {
        for (words in listOf("افتح الباب", "افتح الشباك", "افتح المطعم القريب", "افتح النافذة", "open the door", "open the window", "open a restaurant near me",
            "افتح جوجل", "play radio two", "شغل سناء موسى", "go to the camp", "واتساب"))
            assertNull(words, SpokenApp.command(words, latin))
        for (words in listOf("مطعم", "مطعم قريب من هنا", "محطة بنزين", "gas station", "coffee")) assertNull(words, SpokenApp.find(words, latin))
        assertNull(SpokenCommand.of("play something on television", latin))
    }

    @Test fun anAppIsKnownByItsPurposeToo() {
        val apps = listOf("Waze", "Google Maps", "Anghami", "Contacts")
        val roles = mapOf("Waze" to com.headswap.desk.desktop.DesktopAppCatalog.Role.NAVIGATION, "Google Maps" to com.headswap.desk.desktop.DesktopAppCatalog.Role.NAVIGATION,
            "Anghami" to com.headswap.desk.desktop.DesktopAppCatalog.Role.MUSIC, "Contacts" to com.headswap.desk.desktop.DesktopAppCatalog.Role.PHONE)
        fun names(pinned: List<String>) = SpokenApp.purposes(apps, pinned, roles::get).let { all -> apps.map { SpokenApp.Name(it, listOf(it) + all[it].orEmpty()) } }
        assertEquals("Waze", SpokenApp.command("افتح الخرائط", names(emptyList())))
        assertEquals("the one that the driver uses", "Google Maps", SpokenApp.command("open maps", names(listOf("Google Maps"))))
        assertEquals("Contacts", SpokenApp.command("افتح التلفون", names(emptyList())))
        assertEquals("Anghami", SpokenApp.find("افتح الموسيقى", names(emptyList())))
    }
}

package com.headswap.desk.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenNoticeTest {
    private fun notice(who: String, text: String, app: String = "WhatsApp") = Notice("k", "app", app, who, text, 0)
    private val arabic = "\u0623\u0646\u0627 \u0641\u064a \u0627\u0644\u0637\u0631\u064a\u0642"

    @Test fun whoAndWhat() {
        assertEquals("Sara. On my way", SpokenNotice.words(notice("Sara", "On my way")))
        assertEquals("the app alone is not named", "Your parcel is here", SpokenNotice.words(notice("Parcels", "Your parcel is here", "Parcels")))
        assertEquals("", SpokenNotice.words(notice("WhatsApp", "  ")))
    }

    @Test fun onlyWhatAPersonWouldReadOut() {
        assertEquals("Sam. Look at this", SpokenNotice.words(notice("Sam \ud83d\ude97", "Look at this https://example.com/a?b=c \ud83d\udc4d\ud83c\udffd\u2764\ufe0f")))
        assertEquals("Sam. First. Second", SpokenNotice.words(notice("Sam", "First \n\n Second")))
        assertEquals("a price is read", "Sam. 5 \u20ac, 100 %", SpokenNotice.words(notice("Sam", "5 \u20ac, 100 %")))
        val long = SpokenNotice.words(notice("Sam", "word ".repeat(400)))
        assertTrue(long.length <= 600 && long.endsWith("word"))
    }

    @Test fun theLettersTellTheLanguage() {
        assertEquals("ar-SA", SpokenNotice.language("Sara. $arabic", listOf("en-US", "ar-SA")))
        assertEquals("en-US", SpokenNotice.language("On my way", listOf("ar-SA", "en-US")))
        assertEquals("nobody has chosen it, and it is read all the same", "ar", SpokenNotice.language(arabic, listOf("en-US")))
        assertEquals("en", SpokenNotice.language("On my way", listOf("ar-JO")))
        assertEquals("fr-FR", SpokenNotice.language("J'arrive", listOf("fr-FR", "en-GB")))
        assertEquals("ja", SpokenNotice.language("\u4eca\u884c\u304d\u307e\u3059", listOf("en-US")))
        assertNull(SpokenNotice.language("18:30", listOf("en-US")))
    }
}

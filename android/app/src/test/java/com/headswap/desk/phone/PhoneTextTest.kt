package com.headswap.desk.phone

import org.junit.Assert.*
import org.junit.Test

class PhoneTextTest {
    @Test fun aNumberIsReadInEveryWriting() {
        assertEquals("+966501234567", PhoneText.number("+966 50 123-4567"))
        assertEquals("0501234567", PhoneText.number("٠٥٠ ١٢٣ ٤٥٦٧"))
        assertEquals("*100#", PhoneText.number("*100#"))
        assertEquals("12", PhoneText.number("1+2"))
        assertEquals("", PhoneText.number("Ahmad"))
    }

    @Test fun theSameNumberWithAndWithoutItsCountry() {
        for (other in listOf("00966501234567", "0501234567", "+966 50 123 4567")) assertTrue(other, PhoneText.same("+966501234567", other))
        assertFalse(PhoneText.same("0501234567", "0501234568"))
        // Short numbers are equal as a whole or not at all.
        assertTrue(PhoneText.same("911", "911"))
        assertFalse(PhoneText.same("911", "1911"))
        assertFalse(PhoneText.same("", ""))
    }

    @Test fun lettersStandOnTheKeysOfAPhone() {
        assertEquals("24623", PhoneText.keys("ahmad"))
        assertEquals("3685", PhoneText.keys(PhoneText.words("أحمد").single()))
        assertEquals("2", PhoneText.keys("٢"))
        assertNull(PhoneText.keys("иван"))
    }

    @Test fun aPersonWithoutAPictureGetsInitials() {
        assertEquals("AH", PhoneText.initials("Ahmad Hassan"))
        assertEquals("AS", PhoneText.initials("ahmad bin saleh"))
        assertEquals("S", PhoneText.initials("Sara"))
        assertEquals("أ", PhoneText.initials("أحمد حسن"))
        assertEquals("", PhoneText.initials("+966 50"))
    }

    @Test fun namesStandUnderTheirLetter() {
        assertEquals("E", PhoneText.letter("Émile"))
        assertEquals("ا", PhoneText.letter("أحمد"))
        assertEquals("ا", PhoneText.letter("إبراهيم"))
        assertEquals("#", PhoneText.letter("24h Taxi"))
        assertEquals("#", PhoneText.letter(""))
    }

    @Test fun aCallHasALength() {
        assertEquals("0:07", PhoneText.duration(7))
        assertEquals("12:30", PhoneText.duration(750))
        assertEquals("1:05:09", PhoneText.duration(3909))
        assertEquals("0:00", PhoneText.duration(-3))
    }

    @Test fun aTimeIsSaidAsOneSaysIt() {
        val day = 86_400_000L
        val noon = 100 * day + 12 * 3_600_000L
        fun ago(back: Long) = PhoneText.ago(noon - back, noon, { it / day }, { "clock" }, { "Mon" }, { "3 May" })
        assertEquals("Just now", ago(20_000))
        assertEquals("12 min ago", ago(12 * 60_000L))
        assertEquals("clock", ago(3 * 3_600_000L))
        assertEquals("Yesterday clock", ago(20 * 3_600_000L))
        assertEquals("Mon clock", ago(3 * day))
        assertEquals("3 May", ago(30 * day))
        assertEquals("3 May", ago(-5 * day))
        // Shortly before midnight is yesterday, but still only minutes ago.
        assertEquals("20 min ago", PhoneText.ago(100 * day - 600_000, 100 * day + 600_000, { it / day }, { "" }, { "" }, { "" }))
    }

    @Test fun codesKeepTheirSigns() {
        assertEquals("*100#", PhoneText.readable("*100#", "100"))
        assertEquals("050 123 4567", PhoneText.readable("0501234567", "050 123 4567"))
        assertEquals("911", PhoneText.readable("911", null))
    }
}

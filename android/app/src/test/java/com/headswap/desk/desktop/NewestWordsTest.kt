package com.headswap.desk.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NewestWordsTest {
    /** Ten letters in a line, torn between words as Android does. */
    private fun lines(text: String): List<Int> {
        val begins = arrayListOf(0)
        var at = 0
        for (word in text.split(" ")) {
            if (at > begins.last() && at + word.length - begins.last() > 10) begins += at
            at += word.length + 1
        }
        return begins
    }

    @Test fun whatFitsStaysAsItIs() {
        assertEquals("", NewestWords.newest("", 2, ::lines))
        assertEquals("I am on my way", NewestWords.newest("I am on my way", 2, ::lines))
    }

    /** The driver sends what stands there. So the last words must never be the ones that are missing. */
    @Test fun theLastWordsAreAlwaysSeen() {
        val said = "I am on my way and will be there in about ten minutes"
        for (most in 1..4) {
            val shown = NewestWords.newest(said, most, ::lines)
            assertTrue(shown, shown.startsWith("\u2026 ") && shown.endsWith(if (most == 1) " minutes" else "ten minutes"))
            assertTrue("$shown in $most lines", lines(shown).size <= most)
        }
        assertEquals("One line more, and everything stands there", said, NewestWords.newest(said, lines(said).size, ::lines))
    }

    @Test fun aSingleWordLongerThanTheRoomIsNotLost() {
        assertTrue(NewestWords.newest("one ${"x".repeat(40)}", 1, ::lines).endsWith("xxx"))
    }
}

package com.headswap.desk.voice

import android.speech.SpeechRecognizer.*
import com.headswap.desk.voice.VoiceTurns.Turn
import org.junit.Assert.*
import org.junit.Test

class VoiceTurnsTest {
    private val both = listOf("ar-SA", "en-US")
    private val first = Turn(both, choosing = true, onDevice = false)

    @Test fun aBusyServiceIsAskedAgainTwice() {
        val turns = VoiceTurns(both, offline = true)
        assertEquals(350L, turns.next(first, ERROR_RECOGNIZER_BUSY)!!.pauseMs)
        assertEquals(700L, turns.next(first, ERROR_SERVER_DISCONNECTED)!!.pauseMs)
        assertNull(turns.next(first, ERROR_RECOGNIZER_BUSY))
    }

    @Test fun withoutInternetThePhoneListensAlone() {
        val turns = VoiceTurns(both, offline = true)
        val alone = turns.next(first, ERROR_NETWORK)!!
        assertEquals(Turn(both, choosing = false, onDevice = true), alone)
        assertTrue(turns.cutOff)
        assertNull(turns.next(alone, ERROR_NETWORK))
        assertNull("The phone has no service of its own", VoiceTurns(both, offline = false).next(first, ERROR_NETWORK))
    }

    @Test fun anUnknownLanguageLeavesTheNextOne() {
        val turns = VoiceTurns(both, offline = false)
        val fixed = turns.next(first, ERROR_LANGUAGE_NOT_SUPPORTED)!!
        assertEquals(Turn(both, choosing = false, onDevice = false), fixed)
        val english = turns.next(fixed, ERROR_LANGUAGE_UNAVAILABLE)!!
        assertEquals(listOf("en-US"), english.languages)
        assertNull(turns.next(english, ERROR_LANGUAGE_NOT_SUPPORTED))
    }

    @Test fun silenceIsGivenOneMoreMoment() {
        val turns = VoiceTurns(both, offline = true)
        assertNotNull(turns.next(first, ERROR_SPEECH_TIMEOUT))
        assertNull(turns.next(first, ERROR_NO_MATCH))
        assertNull("A missing permission does not come back by asking", turns.next(first, ERROR_INSUFFICIENT_PERMISSIONS))
    }
}

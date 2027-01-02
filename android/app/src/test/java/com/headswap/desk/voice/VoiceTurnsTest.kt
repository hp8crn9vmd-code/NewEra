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

    @Test fun aPhoneThatHearsNothingLeavesItToTheCar() {
        val turns = VoiceTurns(both, offline = true, VoiceMicrophone.AUTOMATIC.ears(heardByCar = false))
        val phone = turns.first(onDevice = false)
        assertFalse(phone.car)
        val car = turns.next(phone, ERROR_SPEECH_TIMEOUT)!!
        assertTrue(car.car)
        assertNull("Two microphones have heard nothing", turns.next(car, ERROR_SPEECH_TIMEOUT))
    }

    @Test fun theCarComesFirstOnceItHasHeardMore() {
        val turns = VoiceTurns(both, offline = true, VoiceMicrophone.AUTOMATIC.ears(heardByCar = true))
        val car = turns.first(onDevice = false)
        assertTrue(car.car)
        assertFalse("A car that sends no sound leaves it to the phone", turns.withoutCar(car)!!.car)
        assertFalse("And is not asked again", turns.next(turns.first(onDevice = false).copy(car = false), ERROR_NO_MATCH)!!.car)
    }

    @Test fun theChosenMicrophoneStays() {
        val phone = VoiceTurns(both, offline = true, VoiceMicrophone.PHONE.ears(heardByCar = true))
        assertFalse(phone.next(phone.first(onDevice = false), ERROR_NO_MATCH)!!.car)
        val car = VoiceTurns(both, offline = true, VoiceMicrophone.CAR.ears(heardByCar = false))
        val turn = car.first(onDevice = false)
        assertTrue(turn.car && car.next(turn, ERROR_NO_MATCH)!!.car)
        assertNull(car.withoutCar(turn))
        assertTrue("Without the internet the same microphone goes on", VoiceTurns(both, true, VoiceTurns.Ears.CAR).next(turn, ERROR_NETWORK)!!.car)
    }

    @Test fun aVoiceWithoutWordsWasPerhapsTheOtherLanguage() {
        val turns = VoiceTurns(both, offline = true, VoiceTurns.Ears.EITHER)
        val second = turns.next(turns.first(onDevice = false), ERROR_NO_MATCH, voice = true)!!
        assertEquals(listOf("en-US", "ar-SA"), second.languages)
        assertFalse("It was heard, so the microphone is the right one", second.car)
    }
}

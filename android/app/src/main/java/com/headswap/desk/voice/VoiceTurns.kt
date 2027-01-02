package com.headswap.desk.voice

import android.speech.SpeechRecognizer

/** The choice of the person. */
enum class VoiceMicrophone(val label: String) {
    AUTOMATIC("Automatic"), PHONE("Phone"), CAR("Car");

    internal fun ears(heardByCar: Boolean) = when (this) {
        PHONE -> VoiceTurns.Ears.PHONE
        CAR -> VoiceTurns.Ears.CAR
        AUTOMATIC -> if (heardByCar) VoiceTurns.Ears.EITHER_CAR_FIRST else VoiceTurns.Ears.EITHER
    }
}

/**
 * What to try next when the speech service of the phone gives up before the driver has said anything. Each way is tried
 * once: a service that is really out of order has to say so soon.
 */
internal class VoiceTurns(private val all: List<String>, private val offline: Boolean, private val ears: Ears = Ears.PHONE) {
    /** Where the voice may come from. [EITHER] and [EITHER_CAR_FIRST] change to the other microphone when one hears nothing. */
    enum class Ears { PHONE, CAR, EITHER, EITHER_CAR_FIRST }

    /**
     * @param choosing the service finds out which of the languages is spoken
     * @param car through the microphone of the car
     */
    data class Turn(val languages: List<String>, val choosing: Boolean, val onDevice: Boolean, val pauseMs: Long = 0, val car: Boolean = false)

    fun first(onDevice: Boolean) = Turn(all, choosing = all.size > 1, onDevice = onDevice, car = ears == Ears.CAR || ears == Ears.EITHER_CAR_FIRST)

    private var busy = 0
    private var silent = false
    private var alone = false
    private var atHome = false
    /** The phone listens by itself, because the service in the internet was out of reach. */
    val cutOff get() = atHome

    /** null: nothing else is left to try. [voice]: somebody spoke, but no words came of it. */
    fun next(now: Turn, error: Int, voice: Boolean = false): Turn? = when (error) {
        // The service still ends the question before this one, or something else lets go of the microphone.
        SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS, SpeechRecognizer.ERROR_SERVER_DISCONNECTED ->
            if (busy++ < MOST_BUSY) now.copy(pauseMs = BUSY_MS * busy) else null
        // An older service does not know how to choose between languages.
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, SpeechRecognizer.ERROR_CLIENT ->
            if (now.choosing) now.copy(choosing = false, pauseMs = 0)
            else if (error == SpeechRecognizer.ERROR_CLIENT) { if (alone) null else { alone = true; now.copy(pauseMs = BUSY_MS) } }
            // The next language of the phone is better than none.
            else now.languages.drop(1).takeIf { it.isNotEmpty() }?.let { now.copy(languages = it, pauseMs = 0) }
        // In a tunnel the phone can still understand by itself.
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
            if (!offline || now.onDevice || atHome) null else { atHome = true; Turn(all, choosing = false, onDevice = true, car = now.car) }
        // A driver who looks at the road first needs a second moment.
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> if (silent) null else {
            silent = true
            // A voice without words was probably another of the languages. No voice at all was the wrong microphone, as with a phone in a bag.
            if (voice && now.languages.size > 1) now.copy(languages = now.languages.drop(1) + now.languages.first(), pauseMs = 0)
            else if (!voice && eitherEar) now.copy(car = !now.car, pauseMs = 0)
            else now.copy(pauseMs = 0)
        }
        else -> null
    }

    /** The car was asked for its microphone and sends no sound. */
    fun withoutCar(now: Turn): Turn? = if (now.car && eitherEar) { eitherEar = false; now.copy(car = false, pauseMs = 0) } else null

    private var eitherEar = ears == Ears.EITHER || ears == Ears.EITHER_CAR_FIRST

    private companion object {
        const val MOST_BUSY = 2
        const val BUSY_MS = 350L
    }
}

package com.headswap.desk.voice

import android.speech.SpeechRecognizer

/**
 * What to try next when the speech service of the phone gives up before the driver has said anything. Each way is tried
 * once: a service that is really out of order has to say so soon.
 */
internal class VoiceTurns(private val all: List<String>, private val offline: Boolean) {
    /** @param choosing the service finds out which of the languages is spoken */
    data class Turn(val languages: List<String>, val choosing: Boolean, val onDevice: Boolean, val pauseMs: Long = 0)

    private var busy = 0
    private var silent = false
    private var alone = false
    private var atHome = false
    /** The phone listens by itself, because the service in the internet was out of reach. */
    val cutOff get() = atHome

    /** null: nothing else is left to try. */
    fun next(now: Turn, error: Int): Turn? = when (error) {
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
            if (!offline || now.onDevice || atHome) null else { atHome = true; Turn(all, choosing = false, onDevice = true) }
        // A driver who looks at the road first needs a second moment.
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> if (silent) null else { silent = true; now.copy(pauseMs = 0) }
        else -> null
    }

    private companion object {
        const val MOST_BUSY = 2
        const val BUSY_MS = 350L
    }
}

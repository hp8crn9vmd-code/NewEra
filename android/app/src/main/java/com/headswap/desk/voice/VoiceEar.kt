package com.headswap.desk.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * One question to the speech service of the phone, through the microphone of the phone. NewEra gets words, never
 * sound, and keeps neither. Main thread only.
 */
internal class VoiceEar(context: Context, private val events: Events) {
    interface Events {
        /** 0..1 */
        fun level(value: Float)
        fun heard(words: String, complete: Boolean)
        fun failed(problem: Problem)
    }

    enum class Problem(val message: String) {
        MICROPHONE("Voice search needs the microphone. On your phone, open NewEra → Settings → Sound → Voice search"),
        NO_SERVICE("This phone has no speech recognition. Install or turn on Speech Services by Google"),
        CALL("Voice search is off during a call"),
        SILENCE("I didn't hear anything. Tap the microphone to try again"),
        NETWORK("Speech recognition can't reach the internet"),
        LANGUAGE("The phone doesn't recognize this language yet. Choose another in NewEra → Settings → Sound → Voice search"),
        OTHER("Voice search didn't work. Tap the microphone to try again")
    }

    // The microphone belongs to the phone, also while the desktop runs on a display with a device of its own.
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(AudioManager::class.java)
    private var recognizer: SpeechRecognizer? = null
    private var attempt = 0
    private var quiet = false
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build()
    private val giveUp = Runnable { finish { events.failed(Problem.SILENCE) } }

    fun listen(languages: List<String>) {
        stop()
        when {
            app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED -> { events.failed(Problem.MICROPHONE); return }
            !available(app) -> { events.failed(Problem.NO_SERVICE); return }
            audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION || audio.mode == AudioManager.MODE_RINGTONE ->
                { events.failed(Problem.CALL); return }
        }
        // Music would be recognized as words.
        audio.requestAudioFocus(focus)
        quiet = true
        start(languages, choosing = languages.size > 1)
    }

    fun stop() = finish { }

    private fun start(languages: List<String>, choosing: Boolean) {
        val mine = ++attempt
        val service = runCatching {
            if (SpeechRecognizer.isRecognitionAvailable(app)) SpeechRecognizer.createSpeechRecognizer(app)
            else SpeechRecognizer.createOnDeviceSpeechRecognizer(app)
        }.getOrNull() ?: return finish { events.failed(Problem.NO_SERVICE) }
        recognizer = service
        main.removeCallbacks(giveUp)
        main.postDelayed(giveUp, LONGEST_MS)
        service.setRecognitionListener(object : RecognitionListener {
            private var last = ""
            private fun live() = attempt == mine && recognizer === service
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() { if (live()) events.level(0f) }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            // The services report about -2 for silence and 10 for a loud voice.
            override fun onRmsChanged(rmsdB: Float) { if (live() && rmsdB.isFinite()) events.level(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)) }
            override fun onPartialResults(results: Bundle?) {
                val words = words(results)
                if (live() && words.isNotEmpty()) { last = words; events.heard(words, false) }
            }
            override fun onResults(results: Bundle?) {
                if (!live()) return
                val words = words(results).ifEmpty { last }
                finish { if (words.isEmpty()) events.failed(Problem.SILENCE) else events.heard(words, true) }
            }
            override fun onError(error: Int) {
                if (!live()) return
                // Some services end with "no match" after they have already told the words.
                if (last.isNotEmpty() && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                    finish { events.heard(last, true) }
                    return
                }
                // An older service does not know how to choose between languages.
                val unknown = error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                    error == SpeechRecognizer.ERROR_CLIENT
                if (choosing && unknown) {
                    release()
                    start(languages, choosing = false)
                    return
                }
                finish { events.failed(problem(error)) }
            }
        })
        runCatching { service.startListening(question(languages, choosing)) }
            .onFailure { finish { events.failed(if (it is SecurityException) Problem.MICROPHONE else Problem.OTHER) } }
    }

    private fun question(languages: List<String>, choosing: Boolean) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languages.first())
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
        if (choosing && Build.VERSION.SDK_INT >= 34) {
            val all = ArrayList(languages)
            putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, all)
            putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_QUICK_RESPONSE)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, all)
        }
    }

    private fun words(results: Bundle?) = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()

    private fun problem(error: Int) = when (error) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> Problem.MICROPHONE
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Problem.SILENCE
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER,
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> Problem.NETWORK
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> Problem.LANGUAGE
        else -> Problem.OTHER
    }

    private fun release() {
        main.removeCallbacks(giveUp)
        recognizer?.let { runCatching { it.cancel() }; runCatching { it.destroy() } }
        recognizer = null
    }

    private fun finish(tell: () -> Unit) {
        // Also when no speech service has started: the music has to come back.
        if (quiet) audio.abandonAudioFocusRequest(focus)
        quiet = false
        attempt++
        release()
        tell()
    }

    companion object {
        private const val LONGEST_MS = 20_000L

        fun available(context: Context) = SpeechRecognizer.isRecognitionAvailable(context) ||
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

        fun phoneLanguages(): List<String> = Resources.getSystem().configuration.locales.let { all ->
            (0 until all.size()).map { all[it].toLanguageTag() }
        }
    }
}

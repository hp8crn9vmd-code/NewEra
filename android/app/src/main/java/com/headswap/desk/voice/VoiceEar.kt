package com.headswap.desk.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.inputmethod.InputMethodManager
import com.headswap.desk.AppLog
import com.headswap.desk.link.CarMicrophone

/**
 * One question to the speech service of the phone, through the microphone of the phone or of the car. The phone's
 * microphone gives NewEra words only; the sound of the car's is passed on. Neither is kept. Main thread only.
 */
internal class VoiceEar(context: Context, private val events: Events) {
    interface Events {
        /** The phone records now. Before that, words would be lost. */
        fun recording()
        /** 0..1 */
        fun level(value: Float)
        /** [others]: what else it may have been, the likeliest first. Only with the complete words. */
        fun heard(words: String, complete: Boolean, others: List<String> = emptyList())
        /** The service has given up in the middle of a sentence. It listens once more, and [recording] follows. */
        fun again()
        fun failed(problem: Problem)
        /** Words have come, through the microphone of the car or of the phone. */
        fun through(car: Boolean) = Unit
    }

    enum class Problem(val message: String) {
        MICROPHONE("Voice search needs the microphone. On your phone, open NewEra → Settings → Sound → Voice search"),
        NO_SERVICE("This phone has no speech recognition. Install or turn on Speech Services by Google"),
        CALL("Voice search is off during a call"),
        SILENCE("I didn't hear anything. Tap the microphone to try again"),
        UNCLEAR("I heard you, but not the words. Tap the microphone and say it again"),
        BLOCKED("Android keeps the phone's microphone closed. Check Microphone access in the phone's Quick Settings, or whether another app records"),
        CAR("The car sends no sound from its microphone. On your phone, open NewEra → Settings → Sound → Microphone and choose Phone"),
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
    private var last = ""
    private val giveUp = Runnable { last.let { words -> val why = nothingHeard(); finish { if (words.isEmpty()) events.failed(why) else events.heard(words, true) } } }
    /** On a loud road the service does not notice that the driver has finished. */
    private val enough = Runnable { recognizer?.let { runCatching { it.stopListening() } }; ended = true; waitForTheRest() }
    /** The service does not listen any more, and works out what it has heard. */
    private var ended = false
    private var again: Runnable? = null
    private var turns = VoiceTurns(emptyList(), false)
    private var carVoice: CarVoice? = null
    /** The loudest moment of this turn, 0..1. Tells silence from words that were not understood. */
    private var peak = 0f
    /** Android hands out silence instead of sound, for example while another app holds the microphone. */
    private var closedByAndroid = false
    private val recorders = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
            // Whose recording it is, Android does not say. A speech service listens with this source.
            if (configs.any { it.clientAudioSource == MediaRecorder.AudioSource.VOICE_RECOGNITION && it.isClientSilenced }) closedByAndroid = true
        }
    }

    /** The words are for a person: with commas and capitals, and with time to think in the middle. */
    private var letter = false

    /**
     * @param ears which microphone, if the car offers one. Otherwise it is the phone's.
     * @param letter the words are a message or a text, and neither a search nor a command
     */
    fun listen(languages: List<String>, ears: VoiceTurns.Ears = VoiceTurns.Ears.PHONE, letter: Boolean = false) {
        stop()
        this.letter = letter
        when {
            app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED -> { events.failed(Problem.MICROPHONE); return }
            !available(app) -> { events.failed(Problem.NO_SERVICE); return }
            calling(audio) -> { events.failed(Problem.CALL); return }
        }
        // Music would be recognized as words.
        audio.requestAudioFocus(focus)
        quiet = true
        val online = SpeechRecognizer.isRecognitionAvailable(app)
        turns = VoiceTurns(languages, online && SpeechRecognizer.isOnDeviceRecognitionAvailable(app),
            if (CarMicrophone.offered) ears else VoiceTurns.Ears.PHONE)
        runCatching { audio.registerAudioRecordingCallback(recorders, main) }
        main.postDelayed(giveUp, LONGEST_MS)
        begin(turns.first(onDevice = !online))
    }

    fun stop() = finish { }

    /** The driver has spoken. Words that are there already are worth more than a last correction that does not come. */
    private fun waitForTheRest() {
        if (last.isEmpty()) return
        main.removeCallbacks(giveUp)
        main.postDelayed(giveUp, REST_MS)
    }

    /** The car is asked for its microphone first, and the speech service only once sound has come. */
    private fun begin(turn: VoiceTurns.Turn) {
        if (!turn.car) { start(turn); return }
        val mine = ++attempt
        fun without() {
            AppLog.i("VOICE: no sound from the car's microphone", false)
            carVoice?.close(); carVoice = null
            val next = turns.withoutCar(turn)
            if (next == null) finish { events.failed(Problem.CAR) } else begin(next)
        }
        val voice = CarVoice { main.post { if (attempt == mine) { again?.let(main::removeCallbacks); again = null; start(turn) } } }
        carVoice = voice
        again = Runnable { again = null; if (attempt == mine) without() }.also { main.postDelayed(it, CAR_MS) }
        if (!voice.open()) { again?.let(main::removeCallbacks); again = null; without() }
    }

    private fun nothingHeard() = when {
        peak >= VOICE_LEVEL -> Problem.UNCLEAR
        closedByAndroid && !fromCar -> Problem.BLOCKED
        else -> Problem.SILENCE
    }
    private var fromCar = false

    /** What a photo of the car screen cannot tell. No word, and no language, is written down. */
    private fun note(turn: VoiceTurns.Turn, end: String) = AppLog.i("VOICE: $end, microphone ${if (turn.car) "car" else "phone"}, " +
        "languages ${turn.languages.size}${if (turn.choosing) " to choose from" else ""}${if (turn.onDevice) ", on the phone alone" else ""}, " +
        "loudest ${(peak * 100).toInt()} %${if (closedByAndroid) ", closed by Android" else ""}", false)

    private fun start(turn: VoiceTurns.Turn) {
        val mine = ++attempt
        peak = 0f
        fromCar = turn.car
        val service = runCatching {
            if (turn.onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(app) else SpeechRecognizer.createSpeechRecognizer(app)
        }.getOrNull() ?: return finish { events.failed(Problem.NO_SERVICE) }
        recognizer = service
        last = ""
        ended = false
        service.setRecognitionListener(object : RecognitionListener {
            private fun live() = attempt == mine && recognizer === service
            override fun onReadyForSpeech(params: Bundle?) { if (live()) events.recording() }
            override fun onBeginningOfSpeech() = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() { if (live()) { events.level(0f); ended = true; waitForTheRest() } }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            // The services report about -2 for silence and 10 for a loud voice.
            override fun onRmsChanged(rmsdB: Float) {
                if (!live() || !rmsdB.isFinite()) return
                val level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                peak = maxOf(peak, level)
                events.level(level)
            }
            override fun onPartialResults(results: Bundle?) {
                val words = words(results)
                if (!live() || words.isEmpty() || words == last) return
                last = words
                if (ended) waitForTheRest() else { main.removeCallbacks(enough); main.postDelayed(enough, if (letter) THINKING_MS else QUIET_MS) }
                events.heard(words, false)
            }
            override fun onResults(results: Bundle?) {
                if (!live()) return
                val all = all(results)
                val words = all.firstOrNull() ?: last
                if (words.isEmpty()) return onError(SpeechRecognizer.ERROR_NO_MATCH)
                note(turn, "understood")
                events.through(turn.car)
                finish { events.heard(words, true, all.filter { it != words }) }
            }
            override fun onError(error: Int) {
                if (!live()) return
                // Some services end with "no match" after they have already told the words. Another loses the internet after the last one.
                val words = last
                if (words.isNotEmpty() && (ended || error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                    finish { events.heard(words, true) }
                    return
                }
                note(turn, "error $error")
                turns.next(turn, error, voice = peak >= VOICE_LEVEL || words.isNotEmpty())?.let { next ->
                    release()
                    attempt++
                    if (words.isNotEmpty()) events.again()
                    main.removeCallbacks(giveUp)
                    main.postDelayed(giveUp, LONGEST_MS)
                    again = Runnable { again = null; begin(next) }.also { main.postDelayed(it, next.pauseMs) }
                    return
                }
                // Without the internet the phone knows fewer languages. That is not for the driver to change in the settings.
                val why = problem(error).let { if (it == Problem.LANGUAGE && turns.cutOff) Problem.NETWORK else if (it == Problem.SILENCE) nothingHeard() else it }
                finish { events.failed(why) }
            }
        })
        runCatching { service.startListening(question(turn.languages, turn.choosing, carVoice?.source)) }
            .onFailure { finish { events.failed(if (it is SecurityException) Problem.MICROPHONE else Problem.OTHER) } }
    }

    private fun question(languages: List<String>, choosing: Boolean, car: ParcelFileDescriptor?) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languages.first())
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
        // Names of apps and people that the service itself knows from this phone. NewEra tells it none.
        putExtra(RecognizerIntent.EXTRA_ENABLE_BIASING_DEVICE_CONTEXT, true)
        // A search and a command are better without: "Open Maps." is no name of an app.
        if (letter) {
            putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
            putExtra(RecognizerIntent.EXTRA_HIDE_PARTIAL_TRAILING_PUNCTUATION, true)
        }
        if (car != null) {
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, car)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, CarMicrophone.SAMPLE_RATE)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
        }
        if (choosing && Build.VERSION.SDK_INT >= 34) {
            val all = ArrayList(languages)
            putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, all)
            putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_QUICK_RESPONSE)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, all)
        }
    }

    private fun all(results: Bundle?) = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
        .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.distinct()
    private fun words(results: Bundle?) = all(results).firstOrNull().orEmpty()

    private fun problem(error: Int) = when (error) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> Problem.MICROPHONE
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Problem.SILENCE
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER,
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> Problem.NETWORK
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> Problem.LANGUAGE
        else -> Problem.OTHER
    }

    private fun release() {
        main.removeCallbacks(enough)
        recognizer?.let { runCatching { it.cancel() }; runCatching { it.destroy() } }
        recognizer = null
        carVoice?.close()
        carVoice = null
    }

    private fun finish(tell: () -> Unit) {
        // Also when no speech service has started: the music has to come back.
        if (quiet) { audio.abandonAudioFocusRequest(focus); runCatching { audio.unregisterAudioRecordingCallback(recorders) } }
        closedByAndroid = false
        quiet = false
        attempt++
        main.removeCallbacks(giveUp)
        again?.let(main::removeCallbacks)
        again = null
        release()
        tell()
    }

    companion object {
        private const val LONGEST_MS = 20_000L
        private const val QUIET_MS = 2_500L
        private const val THINKING_MS = 3_800L
        private const val REST_MS = 3_000L
        /** A head unit that has not sent any sound by then will not. */
        private const val CAR_MS = 2_000L
        /** Silence in a car stays below this. */
        private const val VOICE_LEVEL = .4f

        fun available(context: Context) = SpeechRecognizer.isRecognitionAvailable(context) ||
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

        fun calling(audio: AudioManager) = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION ||
            audio.mode == AudioManager.MODE_RINGTONE

        /** Somebody can listen now: allowed, possible, and nobody is on the phone. */
        fun free(context: Context) = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
            available(context) && !calling(context.getSystemService(AudioManager::class.java))

        fun phoneLanguages(): List<String> = Resources.getSystem().configuration.locales.let { all ->
            (0 until all.size()).map { all[it].toLanguageTag() }
        }

        /** What the person writes in: on a phone in English the keyboard tells that they speak Arabic too. */
        fun keyboardLanguages(context: Context): List<String> = runCatching {
            context.applicationContext.getSystemService(InputMethodManager::class.java).getEnabledInputMethodSubtypeList(null, true)
                .filter { it.mode == "keyboard" && !it.isAuxiliary }.map { it.languageTag.ifEmpty { @Suppress("DEPRECATION") it.locale.replace('_', '-') } }
        }.getOrDefault(emptyList())
    }
}

package com.headswap.desk.notify

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.headswap.desk.AppLog
import com.headswap.desk.voice.VoiceEar
import com.headswap.desk.voice.VoiceLanguage
import java.util.Locale

/**
 * Reads one notification aloud, after a tap and never by itself, with the voice that the phone has. It is heard where the
 * directions are heard, and music becomes quieter for it. What is read is given to that voice and to nobody else, and never
 * written down. Main thread only.
 */
internal class ReadAloud(context: Context, private val changed: () -> Unit, private val tell: (String) -> Unit) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(AudioManager::class.java)
    private val kind = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(kind)
        .setOnAudioFocusChangeListener({ change -> if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop() }, main).build()
    private var voice: TextToSpeech? = null
    private var ready = false
    private var run = 0
    /** The notification that is being read. */
    var key: String? = null
        private set
    private val letGo = Runnable { release() }
    private val tooLate = Runnable { failed("The phone's voice did not answer. Try again") }

    fun read(notice: Notice) {
        stop()
        val words = SpokenNotice.words(notice)
        if (words.isBlank()) { tell("There is nothing to read"); return }
        if (VoiceEar.calling(audio)) { tell("Nothing is read during a call"); return }
        key = notice.key
        val mine = ++run
        main.removeCallbacks(letGo)
        main.postDelayed(tooLate, ANSWER_MS)
        changed()
        if (ready) speak(mine, words) else {
            release()
            var begun: TextToSpeech? = null
            begun = TextToSpeech(app) { status -> main.post {
                if (voice !== begun) return@post
                if (status == TextToSpeech.SUCCESS) { ready = true; if (run == mine) speak(mine, words) }
                else { release(); if (run == mine) failed("This phone has no voice to read with. Install Speech Services by Google") }
            } }
            voice = begun
        }
    }

    private fun speak(mine: Int, words: String) {
        val voice = voice ?: return
        val tag = SpokenNotice.language(words, VoiceEar.phoneLanguages())
        val known = if (tag == null) TextToSpeech.LANG_AVAILABLE else runCatching { voice.setLanguage(Locale.forLanguageTag(tag)) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (known < TextToSpeech.LANG_AVAILABLE) { failed("The phone has no voice for ${VoiceLanguage.name(tag!!)} yet. Its settings have one under Text-to-speech"); return }
        voice.setAudioAttributes(kind)
        voice.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            private fun mine(id: String?, then: () -> Unit) { main.post { if (id == "$run" && key != null) then() } }
            override fun onStart(id: String?) = mine(id) { main.removeCallbacks(tooLate); AppLog.i("NOTICES one is read aloud", false) }
            override fun onDone(id: String?) = mine(id, ::stop)
            @Deprecated("Deprecated in Java") override fun onError(id: String?) = mine(id) { failed(NOT_READ) }
            override fun onError(id: String?, error: Int) = mine(id) { AppLog.i("NOTICES reading aloud: error $error", false); failed(NOT_READ) }
        })
        audio.requestAudioFocus(focus)
        if (voice.speak(words, TextToSpeech.QUEUE_FLUSH, Bundle(), "$mine") != TextToSpeech.SUCCESS) { release(); failed(NOT_READ) }
    }

    private fun failed(why: String) { stop(); tell(why) }

    fun stop() {
        if (key == null) return
        run++
        key = null
        main.removeCallbacks(tooLate)
        if (ready) runCatching { voice?.stop() }
        audio.abandonAudioFocusRequest(focus)
        // The next message may come soon, and a voice takes a moment to get ready.
        main.removeCallbacks(letGo)
        main.postDelayed(letGo, KEEP_MS)
        changed()
    }

    private fun release() { main.removeCallbacks(letGo); ready = false; voice?.let { runCatching { it.shutdown() } }; voice = null }

    fun destroy() { stop(); release(); main.removeCallbacksAndMessages(null) }

    private companion object {
        /** A voice from the internet takes some seconds. */
        const val ANSWER_MS = 8_000L
        const val KEEP_MS = 60_000L
        const val NOT_READ = "The phone's voice could not read it"
    }
}

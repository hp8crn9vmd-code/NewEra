package com.headswap.desk.dex

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper

/**
 * Whether an app plays a video now. Android says what kind of sound is played, without the name of the app, and only when it
 * changes. Music and speech say so themselves. A browser says nothing, and most often it is a video.
 */
internal class VideoPlayback(context: Context) : AutoCloseable {
    private val audio = context.getSystemService(AudioManager::class.java)
    @Volatile var playing = false
        private set
    private val callback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) = update(configs)
    }

    init {
        audio.registerAudioPlaybackCallback(callback, Handler(Looper.getMainLooper()))
        update(audio.activePlaybackConfigurations)
    }

    private fun update(configs: List<AudioPlaybackConfiguration>) {
        playing = configs.any { isVideo(it.audioAttributes.usage, it.audioAttributes.contentType) }
    }

    override fun close() {
        audio.unregisterAudioPlaybackCallback(callback)
        playing = false
    }

    companion object {
        fun isVideo(usage: Int, content: Int) = when (content) {
            AudioAttributes.CONTENT_TYPE_MOVIE -> usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_UNKNOWN
            AudioAttributes.CONTENT_TYPE_UNKNOWN -> usage == AudioAttributes.USAGE_MEDIA
            else -> false
        }
    }
}

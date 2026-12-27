package com.headswap.desk.dex

import android.media.AudioManager

/** The generation also changes if a complete interruption occurs between recorder reads. */
internal class DesktopAudioInterruption {
    data class State(val generation: Long = 0, val blocked: Boolean = false)
    @Volatile var state = State()
        private set

    fun updateMode(mode: Int) {
        val blocked = when (mode) {
            AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION,
            AudioManager.MODE_CALL_REDIRECT, AudioManager.MODE_COMMUNICATION_REDIRECT -> true
            else -> false
        }
        val previous = state
        if (previous.blocked != blocked) state = State(previous.generation + 1, blocked)
    }
}

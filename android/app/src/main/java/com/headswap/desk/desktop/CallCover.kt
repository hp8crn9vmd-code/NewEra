package com.headswap.desk.desktop

import android.media.AudioManager

/**
 * The car page has gone out of sight. When does it come back by itself? Only while a call rings or is held: then the page of
 * the call lies on top of it. The phone app may show its page again, for example after a tap on "Return to call", and it is
 * taken away again. A phone that insists wins after [MOST] times in [WINDOW_MS], because two pages must not fight on the car screen.
 */
internal class CallCover {
    enum class Step { NOTHING, LOOK_AGAIN, COME_BACK }

    private var since = NEVER
    private val times = ArrayDeque<Long>()
    /** The way back has been asked for. The intent that brings the page is not a wish for Home. */
    var comesBack = false
        private set

    fun begin(now: Long) { since = now; comesBack = false }
    fun over() { since = NEVER; comesBack = false }

    /** The sound of the phone changes to a call a moment before or after its page is there. */
    fun look(now: Long, call: Boolean): Step {
        if (since == NEVER || comesBack) return Step.NOTHING
        if (!call) return if (now - since < WATCH_MS) Step.LOOK_AGAIN else Step.NOTHING.also { since = NEVER }
        while (times.isNotEmpty() && now - times.first() > WINDOW_MS) times.removeFirst()
        if (times.size >= MOST) return Step.NOTHING.also { since = NEVER }
        times.addLast(now)
        comesBack = true
        return Step.COME_BACK
    }

    companion object {
        /** A call of the phone rings or is held. A call of a messenger has its page in the window of that app. */
        val CALL_MODES = setOf(AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL)
        const val LOOK_MS = 300L
        const val WATCH_MS = 4_000L
        const val WINDOW_MS = 60_000L
        const val MOST = 4
        private const val NEVER = Long.MIN_VALUE
    }
}

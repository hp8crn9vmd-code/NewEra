package com.headswap.desk.link.carlink

import android.view.KeyEvent
import carlinkpro.sdk.Touch

/** One touch in desktop pixels, in the shape AaBridgeCore.onCarlifeTouch takes: finger 0 and, if present, finger 1. */
internal data class CarLinkFinger(val action: Int, val x: Int, val y: Int, val x2: Int = 0, val y2: Int = 0)

/**
 * Head unit touches to desktop touches. A finger that leaves the picture ends the gesture with a cancel, and the rest
 * of that gesture is ignored until the next touch down: a half-mapped gesture could press something else.
 */
internal class CarLinkTouchMapper {
    private var down = false

    fun map(touch: Touch, width: Int, height: Int): CarLinkFinger? {
        val act = touch.action and 0xFF
        if (act == CANCEL) return cancel()
        val fitted = touch.fit(width, height) ?: return cancel()
        val first = fitted.points[0]
        val second = fitted.points.getOrNull(1)
        when (act) {
            DOWN -> down = true
            UP -> { if (!down) return null; down = false }
            MOVE, POINTER_DOWN, POINTER_UP -> if (!down) return null
            else -> return null
        }
        return CarLinkFinger(touch.action, first.x, first.y, second?.x ?: 0, second?.y ?: 0)
    }

    private fun cancel(): CarLinkFinger? {
        if (!down) return null
        down = false
        return CarLinkFinger(CANCEL, 0, 0)
    }

    private companion object {
        const val DOWN = 0; const val UP = 1; const val MOVE = 2; const val CANCEL = 3
        const val POINTER_DOWN = 5; const val POINTER_UP = 6
    }
}

/** Head unit keys use Android key codes. Only what a car control means is passed on, once per press. */
internal object CarLinkKeys {
    private val allowed = setOf(
        KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_VOICE_ASSIST,
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
    )

    /** A null [action] is an instantaneous key; otherwise only the press counts, since the desktop sends both halves. */
    fun accept(code: Int, action: Int?): Boolean = code in allowed && (action == null || action == KeyEvent.ACTION_DOWN)
}

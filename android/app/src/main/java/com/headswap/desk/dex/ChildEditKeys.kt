package com.headswap.desk.dex

import android.view.KeyEvent

/** The only keys that the voice input may press in an app. Each is a complete series of presses, so none stays down. */
internal object ChildEditKeys {
    const val SELECT_ALL = 1
    const val END = 2
    const val PASTE = 3
    const val ENTER = 4

    data class Press(val action: Int, val code: Int, val meta: Int)

    fun presses(key: Int): List<Press> = when (key) {
        SELECT_ALL -> withControl(KeyEvent.KEYCODE_A)
        END -> withControl(KeyEvent.KEYCODE_MOVE_END)
        PASTE -> withControl(KeyEvent.KEYCODE_V)
        ENTER -> tap(KeyEvent.KEYCODE_ENTER, 0)
        else -> throw IllegalArgumentException("Unknown editing key")
    }

    private fun tap(code: Int, meta: Int) = listOf(Press(KeyEvent.ACTION_DOWN, code, meta), Press(KeyEvent.ACTION_UP, code, meta))

    /** Like a keyboard, because some apps look at the Control key itself. */
    private fun withControl(code: Int): List<Press> {
        val control = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        return listOf(Press(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT, control)) + tap(code, control) +
            Press(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT, 0)
    }
}

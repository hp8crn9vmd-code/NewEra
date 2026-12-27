package com.headswap.desk.dex

import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test

class ChildEditKeysTest {
    @Test fun everyKeyThatGoesDownComesUp() {
        for (key in 1..4) {
            val held = ArrayList<Int>()
            for (press in ChildEditKeys.presses(key)) {
                if (press.action == KeyEvent.ACTION_DOWN) held += press.code else assertTrue(held.remove(press.code))
            }
            assertTrue(held.isEmpty())
        }
    }

    @Test fun nothingElseCanBePressed() {
        for (key in listOf(0, 5, -1, KeyEvent.KEYCODE_ENTER)) assertTrue(runCatching { ChildEditKeys.presses(key) }.isFailure)
        val codes = (1..4).flatMap { ChildEditKeys.presses(it) }.mapTo(HashSet()) { it.code }
        assertEquals(setOf(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_V, KeyEvent.KEYCODE_ENTER), codes)
    }
}

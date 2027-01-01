package com.headswap.desk.dex

import android.view.KeyEvent

/** InputManager: the answer comes when the app has dealt with the event. */
internal const val WAIT_FOR_FINISH = 2

/**
 * Editing keys for an app, each one only after the app has dealt with the one before. Sent all at once they would pile up
 * while the keyboard still starts, and Android then hands some of them over twice or to nobody.
 */
internal class KeySeries(private val presses: List<ChildEditKeys.Press>, private val longestMs: Long, private val clock: () -> Long,
    private val send: (press: ChildEditKeys.Press, down: Long, wait: Boolean) -> Boolean) {

    /** False if the app did not take them in time. The rest is not sent then, and no key stays down. */
    fun run(): Boolean {
        val end = clock() + longestMs
        val held = ArrayList<ChildEditKeys.Press>()
        var down = 0L
        try {
            for (press in presses) {
                if (clock() > end) return false
                if (press.action == KeyEvent.ACTION_DOWN) { down = clock(); held += press } else held.removeAll { it.code == press.code }
                if (!send(press, down, true)) return false
            }
            return true
        } finally {
            for (press in held.asReversed()) runCatching { send(press.copy(action = KeyEvent.ACTION_UP, meta = 0), down, false) }
        }
    }
}

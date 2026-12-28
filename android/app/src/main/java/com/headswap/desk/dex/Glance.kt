package com.headswap.desk.dex

import android.os.SystemClock

/**
 * An answer of Android that a page needs several times for one look. Each question goes to another process, and the page
 * stands still until it answers: asking once per look keeps it ready for a finger. For showing only. Whatever decides
 * something asks anew, or calls [forget] first.
 */
internal class Glance<T : Any>(private val forMs: Long, private val now: () -> Long = SystemClock::elapsedRealtime, private val ask: () -> T) {
    private var answer: T? = null
    private var at = 0L

    operator fun invoke(): T {
        val time = now()
        answer?.takeIf { time - at in 0 until forMs }?.let { return it }
        return ask().also { answer = it; at = time }
    }

    fun forget() { answer = null }
}

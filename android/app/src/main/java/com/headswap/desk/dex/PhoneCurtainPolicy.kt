package com.headswap.desk.dex

/** When the phone goes dark over its apps: after [timeout] without a touch, or on request, and only during a car session. */
internal class PhoneCurtainPolicy {
    /** [watch]: a countdown runs, so the phone must stay awake and tell about touches. */
    data class State(val watch: Boolean, val curtain: Boolean)

    private var quietSince: Long? = null
    var shown = false
        private set

    fun refresh(ready: Boolean, timed: Boolean, now: Long, timeoutMs: Long): State {
        if (!ready) { quietSince = null; shown = false }
        if (!ready || shown) return State(watch = false, curtain = shown)
        if (!timed || timeoutMs <= 0) { quietSince = null; return State(watch = false, curtain = false) }
        val since = quietSince ?: now.also { quietSince = it }
        if (now - since >= timeoutMs) { shown = true; return State(watch = false, curtain = true) }
        return State(watch = true, curtain = false)
    }

    fun touched(now: Long) { if (!shown) quietSince = now }

    fun show() { shown = true }

    fun wake(now: Long) { shown = false; quietSince = now }
}

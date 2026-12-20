package com.headswap.desk.reserve

/** Process-scoped main-thread state. A cancelled reward request must not cancel SDK readiness
 * or let a stale callback start an ad. No second SDK initialization after partial failure. */
internal class SdkReadinessGate {
    enum class State { NOT_STARTED, WAITING, READY, FAILED }
    var state = State.NOT_STARTED
        private set
    private var generation = 0L

    fun begin(): Long? {
        if (state != State.NOT_STARTED) return null
        state = State.WAITING
        return ++generation
    }

    fun ready(token: Long): Boolean {
        if (token != generation || state != State.WAITING) return false
        state = State.READY
        return true
    }

    fun fail(token: Long) {
        if (token == generation && state == State.WAITING) state = State.FAILED
    }

    fun canRequest() = state == State.READY
}

package com.headswap.desk.dex

/**
 * Tells an input that is late from a display service that is stuck. All work on the display waits in one queue, so a tap
 * can wait behind an app that opens slowly. When its time is over before its turn came, only that tap is lost. Ending the
 * desktop for it would take the whole screen away because of one slow app (HeadSwap ADR 0080 names this case).
 */
internal class DesktopInputTurn(private val stuckMs: Long) {
    private var waitingSince = NEVER

    /** One input. Exactly one of [begin] and [giveUp] succeeds. */
    inner class Ticket {
        private var decided = false

        /** The input's turn came. false = it was given up before that. */
        fun begin(): Boolean = synchronized(this@DesktopInputTurn) {
            waitingSince = NEVER // The queue moves.
            if (decided) false else { decided = true; true }
        }

        /** The input's time is over. false = it is running already, or the queue has not moved for [stuckMs]. */
        fun giveUp(nowMs: Long): Boolean = synchronized(this@DesktopInputTurn) {
            if (decided) return false
            if (waitingSince == NEVER) waitingSince = nowMs
            if (nowMs - waitingSince >= stuckMs) return false
            decided = true
            true
        }
    }

    private companion object { const val NEVER = Long.MIN_VALUE }
}

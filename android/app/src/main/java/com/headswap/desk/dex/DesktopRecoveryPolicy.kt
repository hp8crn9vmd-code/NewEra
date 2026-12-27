package com.headswap.desk.dex

/** Main-looper retry budget for one CarLife connection, independent of Activity recreation. */
internal class DesktopRecoveryPolicy {
    data class Attempt(val token: Long, val number: Int, val delayMs: Long)
    private var serial = 0L
    private var attempts = 0
    private var lastAttemptAt = 0L
    private var pending: Attempt? = null
    private var isolatedConnection = false

    /** A new transport session always resets the budget. */
    fun newConnection() {
        cancel()
        attempts = 0
        isolatedConnection = false
    }

    /** A failed replacement has no display yet; keep the original connection's proven isolation. */
    fun observeIsolation(confirmed: Boolean): Boolean {
        isolatedConnection = isolatedConnection || confirmed
        return isolatedConnection
    }

    /**
     * Two attempts, so that a desktop that cannot start is not started forever. With [renew], a desktop that has worked
     * for [LIVED_MS] since the last attempt gets both of them again: on a long drive Android can end the helper more than
     * twice, and each time is a new event (HeadSwap ADR 0083).
     */
    fun begin(eligible: Boolean, nowMs: Long, renew: Boolean = false): Attempt? {
        if (!eligible || pending != null) return null
        if (renew && attempts > 0 && nowMs - lastAttemptAt >= LIVED_MS) attempts = 0
        if (attempts >= 2) return null
        attempts++
        lastAttemptAt = nowMs
        return Attempt(++serial, attempts, if (attempts == 1) 1_000 else 3_000).also { pending = it }
    }

    fun isCurrent(attempt: Attempt): Boolean = pending === attempt

    fun consume(attempt: Attempt): Boolean {
        if (!isCurrent(attempt)) return false
        pending = null
        return true
    }

    /** Stop/detach cancels a queued callback without manufacturing another retry budget. */
    fun cancel() { pending = null; serial++ }

    companion object {
        /** Longer than a start that fails at its slowest step, so that such a start never renews the budget. */
        const val LIVED_MS = 60_000L

        /** Never unlock or keep the phone awake to recover an already isolated car desktop. */
        fun phoneStateEligible(interactive: Boolean, locked: Boolean,
                               confirmedIsolatedSession: Boolean): Boolean =
            confirmedIsolatedSession || interactive && !locked

        /** Source recovery belongs to the active output, not to the USB attachment mechanism. */
        fun transportEligible(kind: String, connected: Boolean, usbAutoStartStopped: Boolean,
                              permittedAccessoryPresent: Boolean): Boolean = connected && when (kind) {
            "usb-aoa" -> !usbAutoStartStopped && permittedAccessoryPresent
            "tcp6" -> true
            else -> com.headswap.desk.link.carlink.CarLinkKind.owns(kind)
        }
    }
}

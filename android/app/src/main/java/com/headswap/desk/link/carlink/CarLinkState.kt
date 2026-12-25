package com.headswap.desk.link.carlink

import carlinkpro.sdk.Reason

/** Written by the session and the service, read by the phone screens (one process). */
internal object CarLinkState {
    /** Why the last CarLink connection didn't start or ended; null when there is nothing to say. */
    @Volatile var note: String? = null
}

/** How a connection ended by itself. A stop by the user or a pulled cable has none. */
internal data class CarLinkEnd(val reason: Reason, val text: String, /** It had shown a picture for a while. */ val steady: Boolean)

/**
 * What follows when a CarLink connection over the cable ends by itself. The head unit stays on the cable, so without this
 * NewEra would either never come back after a short loss or repeat a refused connection forever.
 */
internal class CarLinkRetry {
    enum class Next { AGAIN, PIN, HOLD }
    private var losses = 0

    fun reset() { losses = 0 }

    fun next(end: CarLinkEnd): Next {
        if (end.steady) losses = 0
        return when {
            asksPin(end.reason) -> Next.PIN
            end.reason != Reason.LOST && end.reason != Reason.TIMEOUT -> Next.HOLD
            losses++ < MAX_LOSSES -> Next.AGAIN
            else -> Next.HOLD
        }
    }

    companion object {
        const val MAX_LOSSES = 3

        /** The pairing on the phone is missing or no longer fits this head unit. */
        fun asksPin(reason: Reason) = reason == Reason.DENIED || reason == Reason.REJECTED || reason == Reason.PAIR_AGAIN

        const val FIRST_PIN = "Enter the PIN shown on the car screen. It is needed only once."

        fun pinText(reason: Reason): String = when (reason) {
            Reason.REJECTED -> "The head unit didn't accept that. Enter the PIN it shows now."
            Reason.PAIR_AGAIN -> "This head unit has to be paired again. Enter the PIN shown on the car screen."
            else -> FIRST_PIN
        }
    }
}

internal object CarLinkText {
    fun end(reason: Reason): String = when (reason) {
        Reason.CANCELLED -> "Disconnected"
        Reason.LOST -> "The connection to the head unit was lost"
        Reason.TIMEOUT -> "The head unit didn't answer in time"
        Reason.DENIED -> "The PIN shown on the head unit is needed"
        Reason.REJECTED -> "The head unit refused the connection. Check the PIN"
        Reason.PAIR_AGAIN -> "This head unit must be paired again"
        Reason.APPROVAL_REQUIRED -> "Approve the phone on the head unit, then connect again"
        Reason.INVALID -> "The head unit sent something this version doesn't support"
        Reason.DISCONNECTED -> "The head unit ended the connection"
        Reason.ERROR -> "CarLink failed on the phone"
    }
}

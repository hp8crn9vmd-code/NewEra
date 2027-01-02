package com.headswap.desk.link.carlink

import carlinkpro.Step
import carlinkpro.sdk.Reason

/** Written by the session and the service, read by the phone screens (one process). */
internal object CarLinkState {
    /** Why the last CarLink connection didn't start or ended; null when there is nothing to say. */
    @Volatile var note: String? = null
}

/** How a connection ended by itself. A stop by the user or a pulled cable has none. */
internal data class CarLinkEnd(val reason: Reason, val text: String, /** It had shown a picture for a while. */ val steady: Boolean)

/**
 * What follows when a CarLink connection ends by itself. Over the cable the head unit is still there, and over Wi-Fi it may
 * well be: without this NewEra would either never come back after a short loss or repeat a refused connection forever.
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

/**
 * When a head unit that is heard over Bluetooth may be connected by itself. One that the driver has just left, or that didn't
 * work, goes on announcing itself: it is left alone until it was silent for a while, which means that the car was away or
 * that the driver has opened CarLink anew. Connect on the phone always tries.
 */
internal class CarLinkAtHand {
    private class Hold(var heardAt: Long)
    private val holds = HashMap<String, Hold>()

    /** After a connection with the head unit [id] that must not simply be repeated. */
    fun hold(id: String, now: Long) { holds[id] = Hold(now) }
    fun clear() = holds.clear()

    fun heard(id: String, now: Long): Boolean {
        val hold = holds[id] ?: return true
        val silent = now - hold.heardAt
        hold.heardAt = now
        if (silent < AWAY_MS) return false
        holds.remove(id)
        return true
    }

    companion object { const val AWAY_MS = 45_000L }
}

internal object CarLinkText {
    /** [step] is where a wireless connection was, which tells the driver where to look. */
    fun end(reason: Reason, step: Step? = null, air: Boolean = false): String = when (reason) {
        Reason.CANCELLED -> "Disconnected"
        Reason.LOST, Reason.TIMEOUT -> when {
            air && step == Step.BLUETOOTH -> "The head unit didn't answer over Bluetooth. Open CarLink on the car screen and try again"
            air && step == Step.NETWORK -> "The phone couldn't join the head unit's Wi-Fi. Turn on Wi-Fi, turn off the hotspot and try again"
            reason == Reason.LOST -> "The connection to the head unit was lost"
            else -> "The head unit didn't answer in time"
        }
        Reason.DENIED -> "The PIN shown on the head unit is needed"
        Reason.REJECTED -> "The head unit refused the connection. Check the PIN"
        Reason.PAIR_AGAIN -> "This head unit must be paired again"
        Reason.APPROVAL_REQUIRED -> "Approve the phone on the head unit, then connect again"
        Reason.INVALID -> "The head unit sent something this version doesn't support"
        Reason.DISCONNECTED -> "The head unit ended the connection"
        Reason.ERROR -> "CarLink failed on the phone"
    }
}

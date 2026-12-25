package com.headswap.desk.link.carlink

import carlinkpro.sdk.Reason

/** What the CarLink screen shows; written by the session and the service, read by the activity (one process). */
internal object CarLinkState {
    const val IDLE = "Not connected"
    @Volatile var status: String = IDLE
    /** The stored pairing no longer matches this head unit: ask before forgetting it. */
    @Volatile var repairNeeded: Boolean = false
}

internal object CarLinkText {
    fun end(reason: Reason): String = when (reason) {
        Reason.CANCELLED -> "Disconnected"
        Reason.LOST -> "The connection to the head unit was lost"
        Reason.TIMEOUT -> "The head unit didn't answer in time"
        Reason.DENIED -> "Enter the PIN shown on the head unit and connect again"
        Reason.REJECTED -> "The head unit refused the connection. Check the PIN"
        Reason.PAIR_AGAIN -> "This head unit must be paired again"
        Reason.APPROVAL_REQUIRED -> "Approve the phone on the head unit, then connect again"
        Reason.INVALID -> "The head unit sent something this version doesn't support"
        Reason.DISCONNECTED -> "The head unit ended the connection"
        Reason.ERROR -> "CarLink failed on the phone"
    }
}

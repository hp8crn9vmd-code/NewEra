package com.headswap.desk.dex

import com.headswap.desk.dex.InitialSetupStatusPolicy.Item
import com.headswap.desk.dex.PhoneHomeActionPolicy.Action
import com.headswap.desk.link.car.CarLifeConnectionMode

/**
 * What the home screen says about the connection: one state and one line about what to do next.
 * It always agrees with the button below it, because both come from the same [Action].
 */
internal object PhoneHomeStatusPolicy {
    enum class Kind { CONNECTED, WORKING, PROBLEM, SETUP, TIME, NOTE, READY }

    /** Something the connection or the activation has to say right now. */
    data class Message(val heading: String, val detail: String)

    data class View(val kind: Kind, val heading: String, val detail: String) {
        /** "Send log" is offered next to a failure, where it is most useful. */
        val offersLog: Boolean get() = kind == Kind.PROBLEM
    }

    /**
     * A live connection always wins over stale flags. A failure is only shown while the user has not stopped the
     * session, so a deliberate stop never reads as an error.
     */
    fun view(action: Action, failed: Boolean, stopped: Boolean, message: Message?, missing: List<Item>,
        mode: CarLifeConnectionMode, automatic: Boolean, screenLost: Boolean = false): View = when {
        action == Action.DISCONNECT -> View(Kind.CONNECTED, "Connected", message?.detail.orEmpty())
        // Older than any failure of a connection: trying again could not help.
        action == Action.ADD_TIME -> View(Kind.TIME, "The Drive Reserve is empty", "Recharge it above to connect.")
        failed && !stopped -> of(Kind.PROBLEM, message) ?: View(Kind.PROBLEM, "Couldn't connect", "Tap Connect to try again.")
        action == Action.CANCEL -> of(Kind.WORKING, message) ?: View(Kind.WORKING, "Connecting…", "")
        action == Action.ACTIVATING || action == Action.CANCEL_ACTIVATION -> of(Kind.WORKING, message) ?: View(Kind.WORKING, "Activating…", "")
        action == Action.FINISH_SETUP -> of(Kind.SETUP, message) ?: View(Kind.SETUP,
            if (missing.size == 1) "One step left" else "Finish setting up", steps(missing))
        action == Action.CONNECT_WIFI -> View(Kind.SETUP, "Activation needs Wi-Fi", "${ActivationStepsPolicy.WHY_WIFI} Then it lasts without Wi-Fi until the phone restarts or NewEra is updated.")
        action == Action.ACTIVATE && screenLost -> of(Kind.SETUP, message) ?: View(Kind.SETUP, SCREEN_LOST, SCREEN_LOST_WHY)
        action == Action.ACTIVATE -> of(Kind.SETUP, message) ?: View(Kind.SETUP, "Activation needed",
            "Android ends it when the phone restarts or NewEra is updated. It takes a moment.")
        else -> of(Kind.NOTE, message) ?: View(Kind.READY, "Ready to connect", howToConnect(mode, automatic))
    }

    /** Android 17 only, and only where the person did not allow [DriveWithoutWifi]. The activation is still there. */
    const val SCREEN_LOST = "The car screen needs Wi-Fi"
    const val SCREEN_LOST_WHY = "Android 17 ended it together with the cable. Connect to Wi-Fi and tap Activate. “${DriveWithoutWifi.TITLE}” makes this the last time."

    /** After a restart or a day the reason of an old attempt says nothing any more. Both times count from the start of the phone. */
    fun recent(startedMs: Long, nowMs: Long): Boolean = startedMs > 0 && nowMs - startedMs in 0 until 10 * 60_000L

    private fun of(kind: Kind, message: Message?) = message?.let { View(kind, it.heading, it.detail) }

    /** "Choose a desktop, then activate NewEra." */
    private fun steps(missing: List<Item>): String =
        missing.mapIndexed { index, item -> if (index == 0) item.label else item.label.replaceFirstChar(Char::lowercase) }
            .joinToString(", then ").let { if (it.isEmpty()) "" else "$it." }

    private fun howToConnect(mode: CarLifeConnectionMode, automatic: Boolean): String = when (mode) {
        CarLifeConnectionMode.USB ->
            if (automatic) "Plug the phone into the car. It connects by itself." else "Plug the phone into the car, then tap Connect."
        CarLifeConnectionMode.WIFI -> "Open CarLife or CarLink on the head unit, then tap Connect."
        CarLifeConnectionMode.AUTO ->
            if (automatic) "Plug the phone into the car, or tap Connect for Wi-Fi."
            else "Tap Connect. The cable is used when it is plugged in, otherwise Wi-Fi."
    }
}

/** At most one line stands below the cards of the home page: a page full of requests is not read. The next one follows. */
internal object PhoneHomeNoticePolicy {
    enum class Notice { SETUP, UPDATE, GRANTS }
    fun shown(setupLeft: Boolean, updateReady: Boolean, grantsLeft: Boolean): Notice? = when {
        setupLeft -> Notice.SETUP
        updateReady -> Notice.UPDATE
        grantsLeft -> Notice.GRANTS
        else -> null
    }
}

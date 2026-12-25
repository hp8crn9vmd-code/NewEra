package com.headswap.desk.dex

/** One next action derived from the actual connection and activation state. */
internal object PhoneHomeActionPolicy {
    enum class Action(val label: String, val enabled: Boolean = true, val stopsSession: Boolean = false) {
        CONNECT("Connect"), ACTIVATE("Activate NewEra"), FINISH_SETUP("Finish setup"),
        ACTIVATING("Activating…", false), CANCEL("Cancel connection", true, true),
        DISCONNECT("Disconnect", true, true)
    }
    fun action(connection: DesktopConnectionButtonPolicy.State, activating: Boolean,
        activationReady: Boolean, setupRemaining: Boolean): Action = when {
        connection == DesktopConnectionButtonPolicy.State.CONNECTED -> Action.DISCONNECT
        connection == DesktopConnectionButtonPolicy.State.CONNECTING -> Action.CANCEL
        activating -> Action.ACTIVATING
        !activationReady && setupRemaining -> Action.FINISH_SETUP
        !activationReady -> Action.ACTIVATE
        else -> Action.CONNECT
    }
}

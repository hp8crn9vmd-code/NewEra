package com.headswap.desk.dex

/** One next action derived from the actual connection and activation state. */
internal object PhoneHomeActionPolicy {
    enum class Action(val label: String, val enabled: Boolean = true, val stopsSession: Boolean = false) {
        CONNECT("Connect"), ACTIVATE("Activate"), FINISH_SETUP("Continue setup"),
        ACTIVATING("Activating…", false), CANCEL("Cancel", true, true),
        DISCONNECT("Disconnect", true, true),
        /** Nothing can start without drive time. The button takes the words of what can be done about it. */
        ADD_TIME("Add drive time")
    }
    fun action(connection: DesktopConnectionButtonPolicy.State, activating: Boolean,
        activationReady: Boolean, setupRemaining: Boolean, driveTime: Boolean = true): Action = when {
        connection == DesktopConnectionButtonPolicy.State.CONNECTED -> Action.DISCONNECT
        connection == DesktopConnectionButtonPolicy.State.CONNECTING -> Action.CANCEL
        activating -> Action.ACTIVATING
        !activationReady && setupRemaining -> Action.FINISH_SETUP
        !activationReady -> Action.ACTIVATE
        !driveTime -> Action.ADD_TIME
        else -> Action.CONNECT
    }
}

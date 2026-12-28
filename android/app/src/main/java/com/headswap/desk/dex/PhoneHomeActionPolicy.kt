package com.headswap.desk.dex

/** One next action derived from the actual connection and activation state. */
internal object PhoneHomeActionPolicy {
    enum class Action(val label: String, val enabled: Boolean = true, val stopsSession: Boolean = false) {
        CONNECT("Connect"), ACTIVATE("Activate"), FINISH_SETUP("Continue setup"),
        ACTIVATING("Activating…", false), CANCEL_ACTIVATION("Cancel"), CANCEL("Cancel", true, true),
        /** Android activates over Wi-Fi only, and there is none. */
        CONNECT_WIFI("Connect to Wi-Fi"),
        DISCONNECT("Disconnect", true, true),
        /** Nothing can start with an empty Drive Reserve, which has a button of its own. */
        ADD_TIME("Recharge")
    }
    fun action(connection: DesktopConnectionButtonPolicy.State, activating: Boolean,
        activationReady: Boolean, setupRemaining: Boolean, driveTime: Boolean = true,
        cancellable: Boolean = false, wifiMissing: Boolean = false): Action = when {
        connection == DesktopConnectionButtonPolicy.State.CONNECTED -> Action.DISCONNECT
        // Before the connection: an activation keeps the page busy too, and its button has to end the activation.
        activating -> if (cancellable) Action.CANCEL_ACTIVATION else Action.ACTIVATING
        connection == DesktopConnectionButtonPolicy.State.CONNECTING -> Action.CANCEL
        !activationReady && setupRemaining -> Action.FINISH_SETUP
        !activationReady && wifiMissing -> Action.CONNECT_WIFI
        !activationReady -> Action.ACTIVATE
        !driveTime -> Action.ADD_TIME
        else -> Action.CONNECT
    }
}

package com.headswap.desk.dex

/** One next action derived from actual connection, entitlement and activation state. */
internal object PhoneHomeActionPolicy {
    enum class Action(val label: String, val enabled: Boolean = true, val stopsSession: Boolean = false) {
        CONNECT("Connect"), ACTIVATE("Activate NewEra"), FINISH_SETUP("Finish setup"),
        CHOOSE_PROFILE("Choose Android Desktop"), SET_UP_WIFI("Set up Wi-Fi"), ACTIVATING("Activating…", false),
        RECHARGING("Recharge in progress…", false), CANCEL("Cancel connection", true, true),
        DISCONNECT("Disconnect", true, true)
    }
    fun action(connection: DesktopConnectionButtonPolicy.State, activating: Boolean, recharging: Boolean,
        profileBlocked: Boolean, activationReady: Boolean, setupRemaining: Boolean, wirelessNeedsSetup: Boolean = false): Action = when {
        connection == DesktopConnectionButtonPolicy.State.CONNECTED -> Action.DISCONNECT
        connection == DesktopConnectionButtonPolicy.State.CONNECTING -> Action.CANCEL
        activating -> Action.ACTIVATING
        recharging -> Action.RECHARGING
        profileBlocked -> Action.CHOOSE_PROFILE
        !activationReady && setupRemaining -> Action.FINISH_SETUP
        !activationReady -> Action.ACTIVATE
        wirelessNeedsSetup -> Action.SET_UP_WIFI
        else -> Action.CONNECT
    }
}

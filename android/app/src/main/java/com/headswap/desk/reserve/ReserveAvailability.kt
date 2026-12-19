package com.headswap.desk.reserve

/** An ordered explanation of existing safety gates; no setting is changed by this policy. */
internal enum class ReserveBlock(val message: String) {
    PHONE_HOME("Open the phone home page"),
    SETUP("Finish the setup screen first"),
    PHONE_ONLY("Recharge on the phone only"),
    SESSION("End the car session before recharging"),
    CABLE("Disconnect the car USB cable"),
    AUTO_CONNECT("Turn off automatic connection to recharge");

    companion object {
        fun reason(homeVisible: Boolean, setupScreen: Boolean, phoneDisplay: Boolean,
            activeOrPending: Boolean, disconnected: Boolean, autoConnect: Boolean): ReserveBlock? = when {
            !homeVisible -> PHONE_HOME
            setupScreen -> SETUP
            !phoneDisplay -> PHONE_ONLY
            activeOrPending -> SESSION
            !disconnected -> CABLE
            autoConnect -> AUTO_CONNECT
            else -> null
        }

        fun noSpaceMessage(remaining: Long): String =
            if (remaining >= ReservePolicy.CAPACITY_SECONDS) "Reserve full"
            else "Recharge available at ${(ReservePolicy.CAPACITY_SECONDS - ReservePolicy.REWARD_SECONDS) / 3600} hours or less"
    }
}

package com.headswap.desk.dex

/**
 * Android 17 draws the car screen with a part of NewEra that ends with every change of the cable, and only debugging can
 * start it again. Over Wi-Fi debugging is not there on the road, so NewEra asks once for a way to it that needs no network.
 */
internal object DriveWithoutWifi {
    const val TITLE = "Drive without Wi-Fi"
    const val QUESTION = "On Android 17 the car screen has to be started again after each drive, and only Android's debugging can do that. " +
        "Allow it here, and Wi-Fi is needed only after a restart of the phone or an update of NewEra, no longer for each drive.\n\n" +
        "This turns on network debugging until the phone restarts. Only devices that you have already allowed can use it. " +
        "It is not encrypted, though, and the port can be seen in every network that the phone joins."

    /** Something else keeps the debugging of this phone open in a network. NewEra changes nothing there. */
    const val REFUSED_TITLE = "Each drive needs Wi-Fi on this phone"
    const val REFUSED = "Something else already uses the network debugging of this phone, so NewEra left it as it is. After a drive, connect to Wi-Fi " +
        "for a moment and tap Activate.\n\nYou can try again under Settings → Activation, best after a restart of the phone."

    /** What a page says about a car screen that Android has ended. A way that this phone has refused is not promised. */
    fun screenLost(refused: Boolean): String = "Android 17 ended it together with the cable. Connect to Wi-Fi and tap Activate." +
        if (refused) "" else " “$TITLE” makes this the last time."
    fun row(refused: Boolean): String = if (refused) "Not possible so far: other debugging uses this phone. Tap to try again" else "Wi-Fi then only after a restart or an update"

    /**
     * Only with NewEra active and in front. [reachable]: setting it up needs debugging over Wi-Fi, which is there right
     * after an activation. [busy]: a car, an activation or another question comes first.
     */
    fun asks(paired: Boolean, active: Boolean, reachable: Boolean, busy: Boolean): Boolean = paired && active && reachable && !busy
}

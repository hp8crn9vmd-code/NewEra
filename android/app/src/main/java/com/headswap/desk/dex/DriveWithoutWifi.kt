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

    /**
     * Only with NewEra active and in front. [reachable]: setting it up needs debugging over Wi-Fi, which is there right
     * after an activation. [busy]: a car, an activation or another question comes first.
     */
    fun asks(paired: Boolean, active: Boolean, reachable: Boolean, busy: Boolean): Boolean = paired && active && reachable && !busy
}

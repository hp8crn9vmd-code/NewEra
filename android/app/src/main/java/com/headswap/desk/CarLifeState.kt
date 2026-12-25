package com.headswap.desk

import com.headswap.desk.aa.AaDensity
import com.headswap.desk.aa.VideoGeometry

/** State for the screen; the service and the session write it, the activity reads it (one process). */
object CarLifeState {
    @Volatile var status: String = "not running"
    @Volatile var accessory: String = "-"
    @Volatile var protocol: String = "-"
    @Volatile var auth: String = "-"
    @Volatile var video: String = "-"
    @Volatile var touch: String = "-"

    /** The video mode of the current/last session (actual, accounting for passthrough); null - there was no session. */
    @Volatile var videoMode: VideoGeometry? = null

    /** The manual AA DPI of the same session (AaDensity.AUTO = the mode's density). */
    @Volatile var densityOverride: Int = AaDensity.AUTO
    @Volatile var running: Boolean = false

    /** The current session runs over Wi-Fi (TCP), not the cable; false - no session or it is over USB. */
    @Volatile var wirelessSession: Boolean = false

    /** The current session speaks CarLink (experimental), not CarLife. */
    @Volatile var carLink: Boolean = false

    /** Wireless (beta, branch B): what is going on now, for the screen; null - the mode is not on. */
    @Volatile var wireless: String? = null

    /**
     * The branch A Bluetooth probe: what the head unit sent over the `carlife` RFCOMM; null - the probe did not run.
     */
    @Volatile var btProbe: String? = null

    /** Wireless auto mode: the chosen car is near over Bluetooth (written by BridgeService). */
    @Volatile var carAuto: Boolean = false

    /** The car Wi-Fi network request: idle / requesting / available / unavailable (written by BridgeService). */
    @Volatile var carNet: String = "idle"

    fun resetSession() {
        protocol = "-"
        auth = "-"
        video = "-"
        touch = "-"
    }

    fun summary(): String =
        "status: $status\naccessory: $accessory\nprotocol: $protocol\nauth: $auth\nvideo: $video\ntouch: $touch" +
            (wireless?.let { "\nwireless: $it" } ?: "")
}

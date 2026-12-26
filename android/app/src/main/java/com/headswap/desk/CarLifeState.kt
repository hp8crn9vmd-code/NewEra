package com.headswap.desk

import com.headswap.desk.aa.VideoGeometry

/** State for the screen; the service and the session write it, the activity reads it (one process). */
object CarLifeState {
    @Volatile var status: String = "not running"

    /** The video mode of the current/last session (actual, accounting for passthrough); null - there was no session. */
    @Volatile var videoMode: VideoGeometry? = null

    @Volatile var running: Boolean = false

    /** The current session runs over Wi-Fi (TCP), not the cable; false - no session or it is over USB. */
    @Volatile var wirelessSession: Boolean = false

    /** The current session speaks CarLink (experimental), not CarLife. */
    @Volatile var carLink: Boolean = false

    /** Wireless (beta, branch B): what is going on now, for the screen; null - the mode is not on. */
    @Volatile var wireless: String? = null
}

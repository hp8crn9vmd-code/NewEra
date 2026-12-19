package com.headswap.desk.dex

/** Process-wide intent, shared by the Activity and notification. No reboot/startup privilege. */
internal class DexAutoConnectPolicy {
    enum class Decision { STOPPED, CONNECT, MONITOR, RESTART }

    var stopped = false
        private set
    private var observed = false
    private var accessoryKey: String? = null
    private var configured = false
    private var userStopped = false

    /**
     * Manual mode (the default): connecting a USB cable never starts CarLife by itself. Only an
     * explicit Connect starts it, and a physical detach returns to the stopped state.
     */
    var manual = false
        set(value) {
            // At process start no session exists yet, so manual mode begins stopped.
            if (value && !configured) stopped = true
            if (!value && configured && field && !userStopped) stopped = false
            configured = true
            field = value
        }

    /** Repeated attach delivery is not a new connection. A real detach/reconnect rearms it. */
    fun observeAccessory(key: String?) {
        if (manual) {
            if (observed && key == null && accessoryKey != null) stopped = true
        } else if (observed && key != null && key != accessoryKey) { stopped = false; userStopped = false }
        accessoryKey = key
        observed = true
    }

    fun stop() { stopped = true; userStopped = true }
    fun resume() { stopped = false; userStopped = false }

    fun decide(explicit: Boolean, serviceAlive: Boolean, sessionReady: Boolean): Decision {
        if (explicit) resume()
        return when {
            stopped -> Decision.STOPPED
            !serviceAlive -> Decision.CONNECT
            !explicit || sessionReady -> Decision.MONITOR
            else -> Decision.RESTART
        }
    }
}

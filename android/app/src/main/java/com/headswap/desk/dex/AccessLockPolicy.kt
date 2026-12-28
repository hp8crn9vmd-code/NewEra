package com.headswap.desk.dex

/** Why the settings of the connection cannot be changed now. It is always said: a dimmed row that says nothing looks broken. */
internal object AccessLockPolicy {
    enum class Lock(val why: String, val beforeAnUpdate: String = why) {
        NONE(""),
        ACTIVATING("The activation is running. Cancel it to change what is dimmed.", "The activation is running. An update waits for it."),
        CONNECTED("Disconnect to change what is dimmed.", "Disconnect from the car to install it."),
        ASKING("Answer Android's question first."),
        BUSY("NewEra is just finishing something. This opens again by itself.")
    }

    fun lock(activating: Boolean, connected: Boolean, busy: Boolean, asking: Boolean): Lock = when {
        activating -> Lock.ACTIVATING
        connected -> Lock.CONNECTED
        asking -> Lock.ASKING
        busy -> Lock.BUSY
        else -> Lock.NONE
    }
}

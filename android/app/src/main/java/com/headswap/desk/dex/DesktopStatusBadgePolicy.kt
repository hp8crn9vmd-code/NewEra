package com.headswap.desk.dex

/** The one-glance state shown above the connection title on the home screen. */
internal object DesktopStatusBadgePolicy {
    enum class Badge(val label: String, val tone: DesktopSetupViews.Tone) {
        CONNECTED("Connected", DesktopSetupViews.Tone.SUCCESS),
        CONNECTING("Connecting", DesktopSetupViews.Tone.PROGRESS),
        NEEDS_ATTENTION("Needs attention", DesktopSetupViews.Tone.ATTENTION),
        ACTIVATION_NEEDED("Activation needed", DesktopSetupViews.Tone.ATTENTION),
        NOT_CONNECTED("Not connected", DesktopSetupViews.Tone.NEUTRAL),
    }

    /**
     * A live connection always wins over stale flags; a failure is only shown while the user has
     * not stopped the session, so "Stopped" never reads as an error.
     */
    fun badge(button: DesktopConnectionButtonPolicy.State, failed: Boolean, stopped: Boolean, accessReady: Boolean): Badge = when {
        button == DesktopConnectionButtonPolicy.State.CONNECTED -> Badge.CONNECTED
        failed && !stopped -> Badge.NEEDS_ATTENTION
        button == DesktopConnectionButtonPolicy.State.CONNECTING -> Badge.CONNECTING
        !accessReady -> Badge.ACTIVATION_NEEDED
        else -> Badge.NOT_CONNECTED
    }

    /** "Send log" is offered next to a failure, where it is most useful. */
    fun offersLog(badge: Badge): Boolean = badge == Badge.NEEDS_ATTENTION
}

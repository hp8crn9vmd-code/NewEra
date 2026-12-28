package com.headswap.desk.dex

/** What still blocks first-run setup, in the order the user should fix it. */
internal object InitialSetupStatusPolicy {
    enum class Item(val label: String) {
        DESKTOP("Choose a desktop"),
        NOTIFICATIONS("Allow NewEra notifications"),
        ACTIVATION("Activate NewEra"),
    }

    fun missing(desktopAvailable: Boolean, notificationsAllowed: Boolean, activationReady: Boolean): List<Item> = buildList {
        if (!desktopAvailable) add(Item.DESKTOP)
        if (!notificationsAllowed) add(Item.NOTIFICATIONS)
        if (!activationReady) add(Item.ACTIVATION)
    }

    /** Setup counts as finished as soon as nothing is missing, even if "Finish setup" was never tapped. */
    fun complete(missing: List<Item>): Boolean = missing.isEmpty()
}

/** Activation after a reboot, an update or a loss is started once, never in a loop. A success allows the next time. */
internal object AutoReactivationPolicy {
    /** Whether debugging can be reached without a hand: over Wi-Fi, or at the port that NewEra keeps until the phone restarts. */
    fun reachable(localPort: Boolean, onWifi: Boolean, debuggingOn: Boolean, mayTurnOn: Boolean): Boolean =
        localPort || onWifi && (debuggingOn || mayTurnOn)

    /** When NewEra opens. [reachable]: nothing has to be turned on by hand first. */
    fun shouldStart(automatic: Boolean, reachable: Boolean, useWifiActivation: Boolean, pairedBefore: Boolean, setupCompleted: Boolean, accessReady: Boolean,
        activationRunning: Boolean, notificationsAllowed: Boolean, lastAttemptKey: String?, currentKey: String): Boolean =
        automatic && reachable && useWifiActivation && pairedBefore && setupCompleted && !accessReady && !activationRunning &&
            notificationsAllowed && lastAttemptKey != currentKey

    /** After a restart or an update, without a page and without a question. */
    fun unattended(mayTurnOnDebugging: Boolean, useWifiActivation: Boolean, pairedBefore: Boolean, setupCompleted: Boolean,
        accessReady: Boolean, busy: Boolean): Boolean =
        mayTurnOnDebugging && useWifiActivation && pairedBefore && setupCompleted && !accessReady && !busy
}

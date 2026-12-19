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

/** Activation after a reboot or an update is offered once per boot and app version, never in a loop. */
internal object AutoReactivationPolicy {
    fun shouldStart(useWifiActivation: Boolean, pairedBefore: Boolean, setupCompleted: Boolean, accessReady: Boolean,
        activationRunning: Boolean, notificationsAllowed: Boolean, lastAttemptKey: String?, currentKey: String): Boolean =
        useWifiActivation && pairedBefore && setupCompleted && !accessReady && !activationRunning &&
            notificationsAllowed && lastAttemptKey != currentKey
}

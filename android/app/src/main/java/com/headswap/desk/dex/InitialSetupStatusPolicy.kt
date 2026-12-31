package com.headswap.desk.dex

/** What still blocks first-run setup, in the order the user should fix it. */
internal object InitialSetupStatusPolicy {
    enum class Item(val label: String) {
        DESKTOP("Choose a desktop"),
        ACTIVATION("Activate NewEra"),
    }

    fun missing(desktopAvailable: Boolean, activationReady: Boolean): List<Item> = buildList {
        if (!desktopAvailable) add(Item.DESKTOP)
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

    /** Wi-Fi is then all that is missing, and only the person can join a network. [open]: NewEra's own page already says it. */
    fun asksForWifi(localPort: Boolean, onWifi: Boolean, mayTurnOn: Boolean, open: Boolean, asked: Boolean): Boolean =
        mayTurnOn && !localPort && !onWifi && !open && !asked

    /** Opening NewEra is then enough for a new code. Only where NewEra may switch its reader on: otherwise pages would open unasked. */
    fun getsNewCode(needed: Boolean, paired: Boolean, reads: Boolean, permitted: Boolean, onWifi: Boolean, accessReady: Boolean): Boolean =
        needed && !paired && reads && permitted && onWifi && !accessReady

    /** The mark for: not in the background any more, but once more when NewEra is opened. */
    fun openOnly(key: String) = "$key-open"

    /** Once per restart, update or loss: in the background, and where that failed, when NewEra is opened. */
    fun tried(last: String?, key: String, open: Boolean): Boolean = last == key || !open && last == openOnly(key)

    /** [reachable]: nothing has to be turned on by hand first. */
    fun eligible(automatic: Boolean, useWifiActivation: Boolean, pairedBefore: Boolean, setupCompleted: Boolean,
        accessReady: Boolean, busy: Boolean, tried: Boolean): Boolean =
        automatic && useWifiActivation && pairedBefore && setupCompleted && !accessReady && !busy && !tried
}

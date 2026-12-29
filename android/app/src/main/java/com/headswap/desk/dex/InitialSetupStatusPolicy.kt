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

/** One automatic start and at most one retry after a Wi-Fi interruption. */
internal object AutoReactivationPolicy {
    /** Whether debugging can be reached without a hand: over Wi-Fi, or at the port that NewEra keeps until the phone restarts. */
    fun reachable(localPort: Boolean, onWifi: Boolean, debuggingOn: Boolean, mayTurnOn: Boolean): Boolean =
        localPort || onWifi && (debuggingOn || mayTurnOn)

    /** When NewEra opens. [reachable]: nothing has to be turned on by hand first. */
    fun eligible(automatic: Boolean, useWifiActivation: Boolean, pairedBefore: Boolean, setupCompleted: Boolean,
        accessReady: Boolean, busy: Boolean, lastAttemptKey: String?, currentKey: String): Boolean =
        automatic && useWifiActivation && pairedBefore && setupCompleted && !accessReady && !busy &&
            (isWaitingForWifi(lastAttemptKey, currentKey) ||
                lastAttemptKey != currentKey && lastAttemptKey?.startsWith("$currentKey:") != true)

    fun startedKey(lastAttemptKey: String?, currentKey: String): String =
        if (isWaitingForWifi(lastAttemptKey, currentKey)) "$currentKey:retried" else "$currentKey:started"

    fun wifiRetryKey(lastAttemptKey: String?, currentKey: String): String? =
        "$currentKey:wifi".takeIf { lastAttemptKey == "$currentKey:started" }

    fun isWaitingForWifi(lastAttemptKey: String?, currentKey: String): Boolean =
        lastAttemptKey == "$currentKey:wifi"
}

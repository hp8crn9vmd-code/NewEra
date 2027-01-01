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

    /** The mark for: ended on purpose. Only the button brings it back. */
    fun ended(key: String) = "$key-ended"

    /**
     * Once per restart, update or loss: in the background, and where that failed, when NewEra is opened. [again]: the next
     * of the few tries that follow by themselves. [car]: the car has just come, which is worth a try of its own.
     */
    fun tried(last: String?, key: String, open: Boolean, again: Boolean = false, car: Boolean = false): Boolean = when (last) {
        ended(key) -> true
        key -> !car
        openOnly(key) -> !open && !again && !car
        else -> false
    }

    /**
     * A phone that has just started is busy, and its Wi-Fi comes and goes. What fails then mostly works a little later.
     * null: NewEra has tried often enough and waits for the person.
     */
    fun nextTryMs(failures: Int): Long? = when (failures) { 1 -> 45_000L; 2 -> 4 * 60_000L; 3 -> 15 * 60_000L; else -> null }

    /** Whatever gives the occasion for another try: an alarm, or the end of a drive. */
    fun mayTryAgain(failures: Int): Boolean = failures == 0 || nextTryMs(failures) != null

    /** Said once, and not for a failure that the next try mostly mends. [pairingLost]: no try can help. */
    fun saysFailure(failures: Int, pairingLost: Boolean): Boolean = pairingLost || failures == 2

    /** How often it has failed since this restart or update. */
    fun failures(stored: String?, key: String): Int = stored?.takeIf { it.startsWith("$key ") }?.substringAfterLast(' ')?.toIntOrNull() ?: 0

    /** [reachable]: nothing has to be turned on by hand first. */
    fun eligible(automatic: Boolean, useWifiActivation: Boolean, pairedBefore: Boolean, setupCompleted: Boolean,
        accessReady: Boolean, busy: Boolean, tried: Boolean): Boolean =
        automatic && useWifiActivation && pairedBefore && setupCompleted && !accessReady && !busy && !tried
}

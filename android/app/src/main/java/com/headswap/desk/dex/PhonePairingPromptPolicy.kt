package com.headswap.desk.dex

/** Entering Android's existing pairing code never depends on discovering its transient port. */
/** What is left to do on Android's own pages. A notification of NewEra comes up there once for each of them. */
internal enum class PairingStage(val title: String, val text: String) {
    TURN_ON("Turn on Wireless debugging", "Flip the switch, then allow this network."),
    OPEN_CODE("Get the pairing code", "Tap the words “Wireless debugging”, then “Pair device with pairing code”."),
    ENTER_CODE("Enter the 6 digits", "They are in Android's window. Keep it open.");

    /** The window may be open without being announced, so only a switch that is off leaves nothing to type. */
    val takesCode get() = this != TURN_ON
}

/** Follows the person through Android's pages: which stage is shown, and when it has to come to the front again. */
internal class PairingStageTracker {
    data class Look(val stage: PairingStage, val changed: Boolean, val alert: Boolean)
    private var shown: PairingStage? = null
    private var port: Int? = null
    private var used: Int? = null
    private var windowAt = 0L
    private var onSince: Long? = null

    /** Android closes the window after a code it refused. The next one has another port. */
    @Synchronized fun windowUsed() { used = port; shown = null }

    /** [debugging] is null on a phone that does not say. [announced]: Android announces its window with the code. */
    @Synchronized fun look(debugging: Boolean?, announced: Int?, now: Long): Look {
        val windowPort = announced.takeIf { it != used }
        val newWindow = windowPort != null && windowPort != port
        if (windowPort != null) { port = windowPort; windowAt = now }
        val on = if (debugging == true) onSince ?: now else null
        onSince = on
        val stage = when {
            // The announcement may pause while the digits are being typed. That must not disturb.
            windowPort != null || shown == PairingStage.ENTER_CODE && now - windowAt < WINDOW_GONE_MS -> PairingStage.ENTER_CODE
            // Until the network is allowed, Android turns the switch on and off again by itself.
            debugging == false || shown == PairingStage.TURN_ON && on != null && now - on < STEADY_MS -> PairingStage.TURN_ON
            else -> PairingStage.OPEN_CODE
        }
        val before = shown
        shown = stage
        return Look(stage, changed = stage != before || newWindow,
            alert = newWindow || before == null || stage.ordinal > before.ordinal)
    }

    private companion object {
        const val WINDOW_GONE_MS = 8_000L
        const val STEADY_MS = 1_000L
    }
}

/** The words for a stage. With a saved pairing a new code is only the second way. [reads]: NewEra does it, the person only answers Android. */
internal object PairingStageText {
    fun title(stage: PairingStage, saved: Boolean, reads: Boolean = false): String = when {
        saved && stage == PairingStage.OPEN_CODE -> "Checking the saved pairing"
        !reads -> stage.title
        stage == PairingStage.TURN_ON -> "Turning on Wireless debugging"
        stage == PairingStage.OPEN_CODE -> "Getting the pairing code"
        else -> "Entering the pairing code"
    }

    fun text(stage: PairingStage, saved: Boolean, reads: Boolean = false): String = when {
        reads && stage == PairingStage.TURN_ON -> "If Android asks about this network, tick “Always allow on this network” and tap Allow."
        reads && !(saved && stage == PairingStage.OPEN_CODE) -> "NewEra does this in Android's settings. Only allow the network if Android asks about it."
        saved && stage == PairingStage.TURN_ON -> "NewEra then goes on by itself, without a new code."
        saved && stage == PairingStage.OPEN_CODE -> "It was not removed. If this takes long, get a new code: ${stage.text}"
        else -> stage.text
    }
}

internal object PhonePairingPromptPolicy {
    fun offer(ready: Boolean, forcePair: Boolean, reconfigurationRequired: Boolean): Boolean =
        forcePair || !ready && !reconfigurationRequired

    const val FRESH_PAIRING_MS = 120_000L

    /** Android confirms a code before it has stored the new key. Until then the key is refused, but no new code is needed. */
    fun keyStillBeingStored(sincePairingMs: Long): Boolean = sincePairingMs in 0 until 15_000L

    /**
     * A busy phone stores it later still, and sometimes not at all. So a new code is asked for, and beside that question
     * the key of the last code is tried again, ever more rarely. Whoever is quicker ends the wait.
     */
    fun tryLateKey(sincePairingMs: Long, tries: Int): Boolean =
        sincePairingMs != Long.MAX_VALUE && LATE_KEY_MS.getOrNull(tries)?.let { sincePairingMs >= it } == true
    private val LATE_KEY_MS = listOf(20_000L, 30_000L, 45_000L, 65_000L, 90_000L, 120_000L)

    /** Delay before the optional code entry reappears while a saved/fresh pairing reconnects. */
    fun savedRetryGraceMs(sincePairingMs: Long): Long =
        if (sincePairingMs in 0 until FRESH_PAIRING_MS) 45_000L else 8_000L

    /** A saved pairing that stays silent this long is not worth waiting for alone: the way to a new code is then said plainly. */
    const val SAVED_SILENT_MS = 25_000L
    /** Before that, a switch that is on without an answer is turned off and on once. */
    const val START_ANEW_MS = 12_000L
    private const val ANEW_ANSWERS_MS = 12_000L
    /** When a new code is asked for. Wireless debugging that was just started anew gets the time to answer. */
    fun newCodeAt(since: Long, graceMs: Long, startedAnewAt: Long): Long =
        maxOf(since + maxOf(graceMs, SAVED_SILENT_MS), if (startedAnewAt < 0) 0 else startedAnewAt + ANEW_ANSWERS_MS)
    /** NewEra keeps its settings closed while it waits, so waiting for nothing has an end. */
    const val SAVED_GIVES_UP_MS = 10 * 60_000L
    const val NO_WIFI_GIVES_UP_MS = 2 * 60_000L

    /** Phones that announce no port are searched for one, and not only once: it may open later. */
    fun scanAgainMs(scans: Int): Long = when (scans) { 0 -> 1_500L; 1 -> 5_000L; 2 -> 10_000L; else -> 30_000L }

    /** The code may take the driver half an hour. After the first minute the phone looks for it less often. */
    fun lookAgainMs(waitedMs: Long): Long = if (waitedMs < 60_000L) 100L else 500L

    fun canRetryWithCode(reason: DexAccessReason): Boolean = reason in setOf(
        DexAccessReason.AUTHORIZATION_REJECTED, DexAccessReason.PAIR_REJECTED,
        DexAccessReason.REFUSED, DexAccessReason.TIMEOUT, DexAccessReason.NETWORK_UNREACHABLE,
        DexAccessReason.CONNECTION_CLOSED, DexAccessReason.TLS_HANDSHAKE, DexAccessReason.TLS_PROTOCOL)
}

/**
 * When a saved key is tried again: at once at a new endpoint or after a change of the radio or of debugging, and after a
 * growing pause where it did not answer. Android's daemon restarts on the port it had, so one silence proves nothing.
 */
internal class SavedAdbRetryGate {
    private var environment: Pair<Boolean?, Int>? = null
    private class Try(val at: Long, val times: Int)
    private val tried = mutableMapOf<DexEndpoint, Try>()
    @Synchronized fun markTried(endpoints: List<DexEndpoint>, state: Pair<Boolean?, Int>, now: Long) {
        observe(state)
        for (endpoint in endpoints) if (endpoint.port in 1..65535) tried[endpoint] = Try(now, (tried[endpoint]?.times ?: 0) + 1)
    }
    /** Says yes once: the caller tries it now. */
    @Synchronized fun fresh(endpoint: DexEndpoint?, state: Pair<Boolean?, Int>, now: Long): Boolean {
        observe(state)
        if (endpoint == null || endpoint.port !in 1..65535) return false
        val before = tried[endpoint]
        if (before != null && now - before.at < pauseMs(before.times)) return false
        if (before == null) tried[endpoint] = Try(now, 0)
        return true
    }
    private fun pauseMs(times: Int): Long = (5_000L shl (times - 1).coerceIn(0, 4)).coerceAtMost(60_000L)
    private fun observe(state: Pair<Boolean?, Int>) {
        if (state != environment) { environment = state; tried.clear() }
    }
}

/** One service attempt, one pending code, and a shared boundary for READY/bootstrap dispatch. */
internal class PhonePairingAttemptGate(private val attempt: String, restoredPrompt: String? = null) {
    private var round = if (restoredPrompt == null) 0L else requireNotNull(PairingContinuationPolicy.round(attempt, restoredPrompt))
    private var prompt: String? = restoredPrompt
    private var pending: String? = null
    private var pairing = false
    private var closed = false

    @Synchronized fun open(): String? {
        if (closed || pending != null || pairing) return null
        if (prompt == null) prompt = "$attempt:${++round}"
        return prompt
    }
    @Synchronized fun token(): String? = prompt.takeUnless { closed }
    @Synchronized fun offer(token: String, code: String): Boolean {
        if (closed || pairing || token != prompt || pending != null || PairingReplyPolicy.code(code) == null) return false
        prompt = null
        pending = code
        return true
    }
    @Synchronized fun hasCode(): Boolean = !closed && pending != null
    @Synchronized fun takeCode(): String? = pending.takeUnless { closed || pairing }.also {
        if (it != null) { pending = null; pairing = true }
    }
    @Synchronized fun pairingFinished() { pairing = false }

    /** A code accepted first must finish pairing before an old probe can claim READY or dispatch. */
    @Synchronized fun complete(): Boolean {
        if (closed || pending != null || pairing) return false
        closed = true
        prompt = null
        return true
    }
    @Synchronized fun cancel() { closed = true; prompt = null; pending = null; pairing = false }
}

package com.headswap.desk.dex

import android.content.Context
import com.headswap.desk.AppLog
import com.headswap.desk.BridgeService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Android 17 ends the display host together with its own debugging, and that starts anew whenever the role of the cable
 * changes, so also at the end of a drive. The activation itself stays. NewEra gets the host back at once where debugging
 * can be reached: the next drive finds it ready, and nobody is sent to an activation that is not missing.
 */
internal object VdmHostKeeper {
    private val worker = ScheduledThreadPoolExecutor(1) { task ->
        Thread(task, "headswap-vdm-keeper").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true }
    private var next: ScheduledFuture<*>? = null

    /** The host was lost, or NewEra was opened and has none. */
    fun lost(context: Context) = plan(context.applicationContext, 0)

    @Synchronized private fun plan(context: Context, attempt: Int, pauseMs: Long? = VdmHostKeeperPolicy.pauseMs(attempt)) {
        next?.cancel(false)
        next = pauseMs?.let { worker.schedule({
            runCatching { turn(context, attempt) }.onFailure { AppLog.i("VDM keeper: ${it.javaClass.simpleName}", false) }
        }, it, TimeUnit.MILLISECONDS) }
    }

    private fun turn(context: Context, attempt: Int) {
        if (!VdmHostRecovery.needsRecovery(context)) return
        // A drive and an activation get the host themselves. Afterwards it may be gone again.
        if (BridgeService.alive || DexState.running || PhonePairingService.active) return plan(context, attempt, VdmHostKeeperPolicy.BUSY_MS)
        if (!VdmHostKeeperPolicy.reachable(IndependentRecoveryAccess.recoveryEndpoint(context) != null,
                WirelessDebugging.onWifi(context) && WirelessDebugging.isOn(context))) return
        val back = VdmHostRecovery.create(context) { DelegatedDesktopAccess.isReady(context) }.use { it.ensureReady() }
        AppLog.i("VDM keeper: the display host is ${if (back) "back" else "not back yet"}, try ${attempt + 1}", false)
        if (!back) plan(context, attempt + 1)
    }
}

internal object VdmHostKeeperPolicy {
    const val BUSY_MS = 10_000L

    /** Debugging needs a moment to start anew. null: the next drive or the next look at NewEra tries again. */
    fun pauseMs(attempt: Int): Long? = when (attempt) { 0 -> 3_000L; 1 -> 15_000L; 2 -> 60_000L; 3 -> 5 * 60_000L; else -> null }

    /** NewEra never turns anything on for this: the port that the person allowed, or debugging that is on anyway. */
    fun reachable(localPort: Boolean, debuggingOnWifi: Boolean): Boolean = localPort || debuggingOnWifi

    /**
     * The display host is only away for a moment: it ran in this activation, and NewEra can reach debugging without a
     * network. Then the phone is ready for the next drive, and its page says so.
     */
    fun returns(hadHost: Boolean, localPort: Boolean, portRefused: Boolean): Boolean = hadHost && localPort && !portRefused
}

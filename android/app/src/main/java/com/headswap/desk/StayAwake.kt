package com.headswap.desk

import android.content.Context
import android.os.PowerManager

/**
 * Keeps the processor of the phone running while its screen is off, for work that nobody watches: a drive, the wait for a
 * car, an activation after a restart. Without it a phone in a pocket stands still between two timers. Every hold ends by
 * itself, so that nothing forgotten drains the battery. Calls from any thread.
 */
internal class StayAwake(private val context: Context, private val tag: String) {
    private var lock: PowerManager.WakeLock? = null

    /** From now on for [ms], however long the hold before was. */
    @Synchronized fun hold(ms: Long) {
        require(ms > 0)
        val lock = lock ?: context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag)
            .apply { setReferenceCounted(false) }.also { lock = it }
        lock.acquire(ms)
    }

    /** Like [hold], and nothing where the phone may sleep already. */
    @Synchronized fun endIn(ms: Long) { if (lock?.isHeld == true) hold(ms) }

    @Synchronized fun release() {
        runCatching { lock?.let { if (it.isHeld) it.release() } }
        lock = null
    }
}

package com.headswap.desk.link.carlink

import com.headswap.desk.dex.DesktopVideoDelivery

/** Measures a run of completed desktop writes so startup, a placeholder or a stalled writer earns no retries. */
internal class CarLinkVideoProgress {
    data class Snapshot(val hasPicture: Boolean, val steady: Boolean)

    private var startedAt = 0L
    private var lastWriteAt: Long? = null
    private var hasPicture = false
    private var steady = false

    @Synchronized fun writeCompleted(now: Long, placeholder: Boolean) {
        if (placeholder) {
            lastWriteAt = null
            return
        }
        val last = lastWriteAt
        if (last == null || now - last > DesktopVideoDelivery.FRESHNESS_MS) startedAt = now
        hasPicture = true
        lastWriteAt = now
        if (now - startedAt >= STEADY_MS) steady = true
    }

    @Synchronized fun snapshot() = Snapshot(hasPicture, steady)

    private companion object {
        const val STEADY_MS = 30_000L
    }
}

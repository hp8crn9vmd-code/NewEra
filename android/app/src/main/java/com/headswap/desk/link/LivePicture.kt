package com.headswap.desk.link

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.headswap.desk.aa.DesktopVideoSelection

/**
 * What the person changes about the picture while the car shows it. The quality changes at once. Another size does too,
 * but not every head unit has to like it: then the car shows nothing, and nobody could find the way back on it. So a new
 * size is on trial. Unless the person says on the phone that they see the picture, the last size comes back by itself.
 */
object LivePicture {
    interface Target {
        /** Whether this connection can take another size. In CarLink the head unit alone decides about it. */
        val takesSize: Boolean
        fun takeSize(selection: DesktopVideoSelection)
        fun takeQuality(bps: Int)
    }

    @Volatile private var target: Target? = null
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val trial by lazy { PictureTrial(SystemClock::elapsedRealtime, { after, work -> main.postDelayed(work, after) }, main::removeCallbacks) }

    fun attach(next: Target) { target = next }
    /** A connection that broke during the trial may have broken on the new size. The next one begins with the last. */
    fun detach(last: Target) {
        if (target !== last) return
        target = null
        main.post { trial.revert() }
    }

    val takesSize: Boolean get() = target?.takesSize == true
    val takesQuality: Boolean get() = target != null
    fun quality(mbps: Int) { target?.takeQuality(mbps * 1_000_000) }
    fun size(selection: DesktopVideoSelection) { target?.takeSize(selection) }

    /** On the main thread, as all below. */
    fun tryOut(back: () -> Unit) = trial.begin(back)
    val onTrial: Boolean get() = trial.running
    val secondsLeft: Int get() = trial.secondsLeft
    fun keep() = trial.keep()
    fun revert() = trial.revert()
}

/** One new size of the picture until the person has seen it. */
internal class PictureTrial(private val now: () -> Long, private val later: (Long, Runnable) -> Unit, private val cancel: (Runnable) -> Unit) {
    private var undo: (() -> Unit)? = null
    private var endsAt = 0L
    private val end = Runnable { revert() }

    /** [back] restores the setting and the picture, also when the page that asked is long gone. */
    fun begin(back: () -> Unit) {
        // Two sizes in a row: what the person has seen is the one before the first.
        if (undo == null) undo = back
        endsAt = now() + LENGTH_MS
        cancel(end)
        later(LENGTH_MS, end)
    }
    val running: Boolean get() = undo != null
    val secondsLeft: Int get() = ((endsAt - now() + 999) / 1000).toInt().coerceAtLeast(0)
    fun keep() { undo = null; cancel(end) }
    fun revert() {
        val back = undo ?: return
        keep()
        back()
    }

    companion object { const val LENGTH_MS = 15_000L }
}

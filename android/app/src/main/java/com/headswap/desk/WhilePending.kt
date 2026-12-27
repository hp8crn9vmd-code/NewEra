package com.headswap.desk

import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Runs [task] every [periodMs] only while [pending] says there is work. [wake] after adding work, from any thread. */
internal class WhilePending(private val executor: ScheduledExecutorService, private val periodMs: Long,
                            private val pending: () -> Boolean, private val task: Runnable) {
    private val scheduled = AtomicBoolean()

    fun wake() {
        if (!pending() || !scheduled.compareAndSet(false, true)) return
        try {
            executor.schedule(::round, periodMs, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) {
            // The session has closed.
        }
    }

    private fun round() {
        task.run()
        // First the flag, then the question: work added in between is seen by one of the two sides.
        scheduled.set(false)
        wake()
    }
}

package com.headswap.desk

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class WhilePendingTest {
    @Test fun runsUntilTheWorkIsDoneAndThenRests() {
        val executor = Executors.newSingleThreadScheduledExecutor()
        try {
            val work = AtomicInteger(); val rounds = AtomicInteger()
            val pump = WhilePending(executor, 1, { work.get() > 0 }) { rounds.incrementAndGet(); if (work.get() > 0) work.decrementAndGet() }
            pump.wake()
            Thread.sleep(30)
            assertEquals("nothing to do", 0, rounds.get())
            work.set(3); pump.wake(); pump.wake()
            until { work.get() == 0 }
            Thread.sleep(30)
            assertEquals("one round for each piece, none after", 3, rounds.get())
        } finally { executor.shutdownNow() }
    }

    @Test fun workAddedDuringTheLastRoundIsNotForgotten() {
        val executor = Executors.newSingleThreadScheduledExecutor()
        try {
            val work = AtomicInteger()
            val pump = WhilePending(executor, 0, { work.get() > 0 }) { work.set(0) }
            repeat(3_000) { work.incrementAndGet(); pump.wake() }
            until { work.get() == 0 }
        } finally { executor.shutdownNow() }
    }

    @Test fun aClosedSessionIsNoFault() {
        val executor = Executors.newSingleThreadScheduledExecutor().apply { shutdownNow(); awaitTermination(1, TimeUnit.SECONDS) }
        WhilePending(executor, 1, { true }) { fail() }.wake()
    }

    private fun until(done: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!done()) { assertTrue("timed out", System.nanoTime() < end); Thread.sleep(1) }
    }
}

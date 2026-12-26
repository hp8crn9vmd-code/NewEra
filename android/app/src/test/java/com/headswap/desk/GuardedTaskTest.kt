package com.headswap.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class GuardedTaskTest {
    @Test
    fun aFailedRoundDoesNotEndTheRepeatedTask() {
        val executor = Executors.newSingleThreadScheduledExecutor()
        try {
            val plain = AtomicInteger()
            val lost = executor.scheduleWithFixedDelay({ plain.incrementAndGet(); error("once") }, 0, 1, TimeUnit.MILLISECONDS)
            runCatching { lost.get(3, TimeUnit.SECONDS) }
            assertTrue("the executor drops a task that throws", lost.isDone)
            assertEquals(1, plain.get())

            val rounds = CountDownLatch(5)
            executor.scheduleWithFixedDelay(GuardedTask("test", { _, _ -> }) {
                rounds.countDown()
                error("every time")
            }, 0, 1, TimeUnit.MILLISECONDS)
            assertTrue("the guarded one goes on", rounds.await(3, TimeUnit.SECONDS))
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun aRepeatedFaultIsReportedOnceUntilTheTaskWorksAgain() {
        val reports = ArrayList<String>()
        val rounds = ArrayDeque(listOf("a", "a", "a", "b", null, "b", "b"))
        val task = GuardedTask("test", { name, e -> reports += "$name ${e.message}" }) { rounds.removeFirst()?.let(::error) }
        repeat(7) { task.run() }
        assertEquals(listOf("test a", "test b", "test b"), reports)
    }
}

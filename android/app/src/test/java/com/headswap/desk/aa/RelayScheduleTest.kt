package com.headswap.desk.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayScheduleTest {
    private val ms = 1_000_000L
    private val schedule = RelaySchedule(100 * ms)

    /** The relay with a clock of its own: pictures come at [fresh], and the result is when one was drawn and how often it looked. */
    private class Run(val drawn: List<Long>, val looks: Int)

    private fun run(fresh: List<Long>, seconds: Int, fps: Int, limitHighFps: Boolean): Run {
        val gate = FrameGate(fps, limitHighFps)
        val drawn = ArrayList<Long>()
        val pictures = ArrayDeque(fresh.map { it * ms })
        var held = false; var lastDraw = 0L; var lastFresh = 0L; var look = Long.MAX_VALUE; var looks = 0
        fun draw(now: Long) { if (gate.shouldEmit(now)) { held = false; lastDraw = now; drawn += now / ms } else held = true }
        fun again(now: Long) { look = minOf(look, now + schedule.waitMs(now, false, held, lastDraw, lastFresh, gate.periodNs()) * ms) }
        while (true) {
            val next = pictures.firstOrNull() ?: Long.MAX_VALUE
            val now = minOf(next, look)
            if (now >= seconds * 1000 * ms) return Run(drawn, looks)
            if (now == next) { pictures.removeFirst(); lastFresh = now; draw(now) }
            else { look = Long.MAX_VALUE; looks++; if (schedule.due(now, false, held, lastDraw, lastFresh, gate.periodNs()) != null) draw(now) }
            again(now)
        }
    }

    @Test fun aStillPictureIsRepeatedTenTimesASecondWithOneLookEach() {
        val run = run(listOf(0), seconds = 10, fps = 30, limitHighFps = true)
        assertEquals(100.0, run.drawn.size.toDouble(), 1.0)
        assertTrue("looked ${run.looks} times", run.looks <= 100)
        assertTrue(run.drawn.zipWithNext { a, b -> b - a }.all { it in 99..101 })
    }

    @Test fun aMovingPictureIsPassedOnAndHardlyLookedAt() {
        val pictures = (0L until 10_000 step 33).toList()
        val run = run(pictures, seconds = 10, fps = 60, limitHighFps = true)
        assertEquals(pictures, run.drawn)
        assertTrue("looked ${run.looks} times", run.looks <= 110)
    }

    @Test fun thePictureTheGateHeldBackIsShownWhenNothingElseComes() {
        // The second picture is 5 ms after the first: too early for 30 a second, and the last one that comes.
        val run = run(listOf(0, 5), seconds = 1, fps = 30, limitHighFps = true)
        assertEquals(0L, run.drawn[0])
        assertTrue("shown at ${run.drawn[1]}", run.drawn[1] in 33..60)
    }

    @Test fun whatIsDueHasAnOrder() {
        val period = 33 * ms
        assertEquals(RelaySchedule.Due.TRANSITION, schedule.due(ms, true, false, 0, 0, period))
        assertNull(schedule.due(50 * ms, false, false, 0, 0, period))
        assertNull(schedule.due(30 * ms, false, true, 0, 0, period))
        assertEquals(RelaySchedule.Due.HELD, schedule.due(33 * ms, false, true, 0, 0, period))
        assertEquals(RelaySchedule.Due.IDLE, schedule.due(100 * ms, false, false, 0, 0, period))
    }

    @Test fun itNeverSpinsWhileTheGateIsClosed() {
        assertEquals(20, schedule.waitMs(200 * ms, false, false, 0, 0, 33 * ms))
        assertEquals(1, schedule.waitMs(100 * ms - 1, false, false, 0, 0, 33 * ms))
    }
}

package com.headswap.desk.dex

import org.junit.Assert.assertEquals
import org.junit.Test

class GlanceTest {
    private var time = 0L
    private var asked = 0
    private val glance = Glance(1_000, { time }) { ++asked }

    @Test fun oneLookAsksOnce() {
        repeat(5) { assertEquals(1, glance()) }
        time = 999
        assertEquals(1, glance())
        time = 1_000
        assertEquals(2, glance())
    }

    @Test fun afterATapItAsksAnew() {
        glance()
        glance.forget()
        assertEquals(2, glance())
    }
}

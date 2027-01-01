package com.headswap.desk.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureTrialTest {
    private var now = 1_000L
    private val waiting = ArrayList<Pair<Long, Runnable>>()
    private val back = ArrayList<String>()
    private val trial = PictureTrial({ now }, { after, work -> waiting += now + after to work }, { work -> waiting.removeAll { it.second === work } })
    private fun pass(ms: Long) {
        now += ms
        waiting.filter { it.first <= now }.also(waiting::removeAll).forEach { it.second.run() }
    }

    @Test fun withoutAnAnswerTheLastSizeComesBack() {
        trial.begin { back += "1280" }
        pass(14_000)
        assertTrue(trial.running)
        assertEquals(1, trial.secondsLeft)
        pass(1_000)
        assertEquals(listOf("1280"), back)
        assertFalse(trial.running)
        pass(60_000)
        assertEquals("Once", listOf("1280"), back)
    }

    @Test fun whatThePersonHasSeenStays() {
        trial.begin { back += "1280" }
        trial.keep()
        pass(60_000)
        trial.revert()
        assertEquals(emptyList<String>(), back)
    }

    @Test fun twoSizesInARowLeadBackToTheOneThatWasSeen() {
        trial.begin { back += "1280" }
        pass(10_000)
        trial.begin { back += "1600, never seen" }
        pass(10_000)
        assertTrue("The second has its own time", trial.running)
        trial.revert()
        assertEquals(listOf("1280"), back)
        assertTrue(waiting.isEmpty())
    }
}

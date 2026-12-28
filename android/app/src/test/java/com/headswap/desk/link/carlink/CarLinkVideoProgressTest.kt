package com.headswap.desk.link.carlink

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarLinkVideoProgressTest {
    @Test fun onlySustainedDesktopWritesEarnAnotherRetryBudget() {
        val progress = CarLinkVideoProgress()
        for (now in 0L..40_000 step 1_000) progress.writeCompleted(now, placeholder = true)
        assertFalse(progress.snapshot().hasPicture)
        assertFalse(progress.snapshot().steady)

        progress.writeCompleted(41_000, placeholder = false)
        assertTrue(progress.snapshot().hasPicture)
        assertFalse(progress.snapshot().steady)
        for (now in 42_000L..70_000 step 1_000) progress.writeCompleted(now, placeholder = false)
        assertFalse(progress.snapshot().steady)
        progress.writeCompleted(71_000, placeholder = false)
        assertTrue(progress.snapshot().steady)
    }

    @Test fun aLongStallOrPlaceholderInterruptsTheWindow() {
        val progress = CarLinkVideoProgress()
        for (now in 0L..29_000 step 1_000) progress.writeCompleted(now, placeholder = false)
        progress.writeCompleted(33_000, placeholder = false)
        assertFalse(progress.snapshot().steady)
        for (now in 34_000L..62_000 step 1_000) progress.writeCompleted(now, placeholder = false)
        progress.writeCompleted(62_500, placeholder = true)
        progress.writeCompleted(63_000, placeholder = false)
        assertFalse(progress.snapshot().steady)
    }
}

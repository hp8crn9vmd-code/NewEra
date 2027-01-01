package com.headswap.desk.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CallPatienceTest {
    private fun wait(service: Boolean = true, log: Boolean = true, named: Boolean = false, since: Long = 0) = CallDesk.patience(service, log, named, since)

    @Test fun aCallerWithoutANameIsWaitedForLonger() {
        assertTrue(wait(named = false) > wait(named = true))
        assertEquals(0, wait(named = true, since = 1_200))
        assertTrue(wait(named = false, since = 1_200) > 0)
    }

    @Test fun everyWaitHasAnEndThatNobodyMissesACallFor() {
        for (service in listOf(true, false)) for (log in listOf(true, false)) for (named in listOf(true, false)) {
            assertEquals(0, wait(service, log, named, since = 2_500))
            // What is left gets shorter, also when something asks again in between.
            assertTrue(wait(service, log, named, since = 300) <= wait(service, log, named, since = 0))
        }
    }

    @Test fun whoMayReadNothingSeesTheCallAtOnce() {
        assertEquals(0, wait(service = false, log = false))
        assertEquals(0, wait(service = false, log = true, named = true))
    }
}

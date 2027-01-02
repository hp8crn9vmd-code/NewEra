package com.headswap.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaitNoticeTest {
    /** Two notices in one place would replace each other, and 1 is the notification that keeps the service alive. */
    @Test fun eachNoticeHasAPlaceOfItsOwn() {
        val places = WaitNotice.entries.map { it.id }
        assertEquals(places.size, places.toSet().size)
        assertTrue(1 !in places)
    }

    @Test fun eachNoticeSaysSomethingOfItsOwn() {
        assertEquals(WaitNotice.entries.size, WaitNotice.entries.map { it.title }.toSet().size)
        assertEquals(WaitNotice.entries.size, WaitNotice.entries.map { it.text }.toSet().size)
    }
}

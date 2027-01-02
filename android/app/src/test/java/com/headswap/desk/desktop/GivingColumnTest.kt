package com.headswap.desk.desktop

import org.junit.Assert.assertEquals
import org.junit.Test

class GivingColumnTest {
    @Test fun whatWasWrittenGivesWayBeforeWhatIsSent() {
        val lines = listOf(3, 5)
        assertEquals(listOf(3, 5), GivingColumn.left(lines, 0))
        assertEquals(listOf(2, 5), GivingColumn.left(lines, 1))
        assertEquals(listOf(1, 5), GivingColumn.left(lines, 2))
        assertEquals(listOf(1, 4), GivingColumn.left(lines, 3))
    }

    @Test fun oneLineOfEachAlwaysStays() {
        val lines = listOf(3, 5)
        assertEquals(6, GivingColumn.spare(lines))
        assertEquals(listOf(1, 1), GivingColumn.left(lines, 6))
        assertEquals(listOf(1, 1), GivingColumn.left(lines, 9))
        assertEquals(0, GivingColumn.spare(listOf(1)))
        assertEquals(0, GivingColumn.spare(emptyList()))
    }
}

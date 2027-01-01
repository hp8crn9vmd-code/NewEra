package com.headswap.desk.phone

import com.headswap.desk.phone.PastCall.Kind.*
import org.junit.Assert.*
import org.junit.Test

class CallHistoryTest {
    private val book = PhoneBook(listOf(Person(1, "Ahmad", listOf(PersonNumber("+966501234567", "Mobile")))))
    private val day = 86_400_000L
    private fun rows(vararg calls: PastCall, missed: Boolean = false) = CallHistory.rows(calls.toList(), book, missed) { it / day }
    private fun title(row: RecentCall) = row.title { "($it)" }

    @Test fun callsWithOnePersonAreOneRow() {
        val rows = rows(PastCall("0501234567", INCOMING, 9 * day + 50, 3), PastCall("+966501234567", OUTGOING, 9 * day + 20, 0),
            PastCall("0112223333", OUTGOING, 9 * day + 10, 5), PastCall("0501234567", INCOMING, 9 * day, 5))
        assertEquals(listOf(2, 1, 1), rows.map { it.calls.size })
        assertEquals(listOf("Ahmad", "(0112223333)", "Ahmad"), rows.map(::title))
        assertEquals("Mobile", rows[0].numberKind)
    }

    @Test fun aMissedCallStaysInSight() {
        val rows = rows(PastCall("0501234567", INCOMING, 9 * day + 50, 3), PastCall("0501234567", MISSED, 9 * day + 20, 0),
            PastCall("0501234567", MISSED, 9 * day + 10, 0))
        assertEquals(listOf(INCOMING to 1, MISSED to 2), rows.map { it.latest.kind to it.calls.size })
    }

    @Test fun anotherDayIsAnotherRow() {
        assertEquals(2, rows(PastCall("0501234567", INCOMING, 9 * day, 3), PastCall("0501234567", INCOMING, 9 * day - 1, 3)).size)
    }

    @Test fun onlyMissedCalls() {
        val rows = rows(PastCall("1", MISSED, 9 * day + 3, 0), PastCall("2", INCOMING, 9 * day + 2, 3), PastCall("1", MISSED, 9 * day + 1, 0), missed = true)
        assertEquals(listOf("1", "1"), rows.map { it.number })
    }

    @Test fun aHiddenNumberIsNobodyAndCannotBeCalled() {
        val hidden = rows(PastCall("0501234567", INCOMING, 9 * day, 3, hidden = true)).single()
        assertEquals("Private number", title(hidden))
        assertFalse(hidden.callable)
        val unknown = rows(PastCall("", MISSED, 9 * day, 0)).single()
        assertEquals("Unknown number", title(unknown))
        assertFalse(unknown.callable)
        assertEquals("Bank", title(rows(PastCall("920000000", INCOMING, 9 * day, 3, cachedName = "Bank")).single()))
    }

    @Test fun missedSinceTheLastCall() {
        assertEquals(2, CallHistory.missedLately(listOf(PastCall("1", MISSED, 9, 0), PastCall("2", MISSED, 8, 0), PastCall("1", INCOMING, 7, 3), PastCall("1", MISSED, 6, 0))))
        assertEquals(0, CallHistory.missedLately(emptyList()))
    }
}

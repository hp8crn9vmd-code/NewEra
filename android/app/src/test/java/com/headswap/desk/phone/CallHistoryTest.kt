package com.headswap.desk.phone

import com.headswap.desk.phone.PastCall.Kind.*
import org.junit.Assert.*
import org.junit.Test

class CallHistoryTest {
    private val book = PhoneBook(listOf(Person(1, "Ahmad", listOf(PersonNumber("+966501234567", "Mobile")))))
    private val day = 86_400_000L
    private fun rows(vararg calls: PastCall, missed: Boolean = false) = CallHistory.rows(calls.toList(), book, if (missed) CallHistory.Show.MISSED else CallHistory.Show.ALL) { it / day }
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

    @Test fun theListShowsOneKindOfCall() {
        val calls = listOf(PastCall("0501234567", INCOMING, 9 * day + 5, 3), PastCall("0599999999", OUTGOING, 9 * day + 4, 3), PastCall("0501234567", PastCall.Kind.DECLINED, 9 * day + 3, 0),
            PastCall("0599999999", MISSED, 9 * day + 2, 0), PastCall("", MISSED, 9 * day + 1, 0, hidden = true))
        fun shown(show: CallHistory.Show) = CallHistory.rows(calls, book, show) { it / day }.map { it.latest.at - 9 * day }
        assertEquals(listOf(5L, 4, 3, 2, 1), shown(CallHistory.Show.ALL))
        assertEquals(listOf(2L, 1), shown(CallHistory.Show.MISSED))
        assertEquals("whoever was answered or declined did call", listOf(5L, 3), shown(CallHistory.Show.INCOMING))
        assertEquals(listOf(4L), shown(CallHistory.Show.OUTGOING))
        assertEquals("nobody knows them", listOf(4L, 2, 1), shown(CallHistory.Show.UNKNOWN))
    }

    @Test fun aSearchAlsoFindsCallersThatAreNoContacts() {
        val calls = listOf(PastCall("+966112223344", MISSED, 9, 0), PastCall("0112223344", MISSED, 8, 0), PastCall("0501234567", INCOMING, 7, 3), PastCall("920000000", INCOMING, 6, 3, cachedName = "City Bank"))
        fun found(text: String) = CallHistory.strangers(calls, book, text, 9).map { it.number }
        assertEquals("once, however it was written", listOf("+966112223344"), found("2223"))
        assertEquals(listOf("920000000"), found("bank"))
        assertEquals("a contact is found among the contacts", emptyList<String>(), found("0501234567"))
        assertEquals(emptyList<String>(), found(" "))
    }
}

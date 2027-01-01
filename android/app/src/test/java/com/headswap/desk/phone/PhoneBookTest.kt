package com.headswap.desk.phone

import org.junit.Assert.*
import org.junit.Test

class PhoneBookTest {
    private fun person(id: Long, name: String, vararg numbers: String, favorite: Boolean = false) =
        Person(id, name, numbers.map { PersonNumber(it, "Mobile") }, favorite = favorite)

    private val book = PhoneBook(listOf(
        person(1, "Ahmad Hassan", "+966 50 123 4567", "011 222 3333"),
        person(2, "Ahmad Ali", "0559998877", favorite = true),
        person(3, "أحمد الرشيد", "0541112223"),
        person(4, "فاطمة", "0567778889"),
        person(5, "Dr. Émile Zola", "+33 1 23 45 67 89"),
        person(6, "Sara Ahmadi", "920000000"),
        person(7, "Taxi", "19")))

    private fun names(matches: List<PhoneBook.Match>) = matches.map { it.person.id }

    @Test fun aCallFindsItsPersonHoweverTheNumberIsWritten() {
        assertEquals(1L, book.find("0501234567")?.first?.id)
        assertEquals(1L, book.find("00966501234567")?.first?.id)
        assertEquals("011 222 3333", book.find("0112223333")?.second?.number)
        assertEquals(7L, book.find("19")?.first?.id)
        assertNull(book.find("0500000000"))
        assertNull(book.find(""))
    }

    @Test fun aNameIsFoundByTheBeginningOfItsWords() {
        assertEquals(listOf(1L, 2L, 6L), names(book.search("ahmad")))
        assertEquals(listOf(1L), names(book.search("hass ah")))
        assertEquals(listOf(5L), names(book.search("emile")))
        assertEquals(listOf(2L), names(book.search("Ahmad Ali")))
        assertEquals(emptyList<Long>(), names(book.search("mad")))
        assertEquals(emptyList<Long>(), names(book.search("  ")))
    }

    @Test fun anArabicNameIsFoundInEverySpelling() {
        for (words in listOf("احمد", "أحمد", "الرشيد", "رشيد", "احمد الرشيد", "رشيد أحمد")) assertEquals(words, listOf(3L), names(book.search(words)))
        for (words in listOf("فاطمة", "فاطمه", "فاط")) assertEquals(words, listOf(4L), names(book.search(words)))
    }

    @Test fun aNumberIsFoundByItsDigits() {
        assertEquals(listOf(2L), names(book.search("055")))
        assertEquals("0559998877", book.search("99988").single().number?.number)
        assertEquals(listOf(1L), names(book.search("٠١١٢٢٢")))
    }

    @Test fun theKeypadFindsNamesInBothScripts() {
        // 24623 is "ahmad", 3685 is "احمد", 83982 is "فاطمة".
        assertEquals(listOf(1L, 2L, 6L), names(book.typed("24623", 5)))
        assertEquals(listOf(3L), names(book.typed("3685", 5)))
        assertEquals(listOf(4L), names(book.typed("83982", 5)))
        assertEquals(listOf(1L), names(book.typed("42772", 5)))
        assertEquals(listOf(1L), names(book.typed("2462342", 5)))
    }

    @Test fun theKeypadFindsNumbers() {
        assertEquals(listOf(2L), names(book.typed("055", 5)))
        assertEquals("011 222 3333", book.typed("0112", 5).single().number?.number)
        assertEquals(1, book.typed("05", 1).size)
        assertEquals(emptyList<Long>(), names(book.typed("*100#", 5)))
        assertEquals(emptyList<Long>(), names(book.typed("", 5)))
    }

    @Test fun onePersonMayHaveOneNumberToCall() {
        assertNull(book.people[0].only)
        assertEquals("0559998877", book.people[1].only?.number)
        val marked = Person(9, "X", listOf(PersonNumber("1", "Home"), PersonNumber("2", "Mobile", preferred = true)))
        assertEquals("2", marked.only?.number)
        assertEquals(listOf(2L), book.favorites.map { it.id })
    }

    /** In its own country a number is typed with 0, and saved with the code of the country. */
    @Test fun theOwnCountryIsTypedWithAZero() {
        assertEquals(listOf(1L), names(book.typed("0501", 9)))
        assertEquals(listOf(1L), names(book.typed("050123", 9)))
        assertEquals("another country, the same way, before a number that only contains the digits", listOf(5L, 1L), names(book.typed("0123", 9)))
        assertEquals("0 alone is the beginning of numbers saved that way", listOf(2L, 3L, 4L), names(book.typed("05", 9)).filter { it != 1L })
    }
}

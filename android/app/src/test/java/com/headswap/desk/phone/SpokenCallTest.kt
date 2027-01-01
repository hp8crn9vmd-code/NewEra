package com.headswap.desk.phone

import org.junit.Assert.*
import org.junit.Test

class SpokenCallTest {
    private fun person(id: Long, name: String, number: String) = Person(id, name, listOf(PersonNumber(number, "Mobile")))
    private val book = PhoneBook(listOf(person(1, "Sara Ali", "0501234567"), person(2, "سارة", "0507654321"), person(3, "لينا", "0551112222"),
        person(4, "Ahmad", "0559998877"), person(5, "أحمد الرشيد", "0541112223"), person(6, "بدر", "0533334444")))

    private fun who(words: String) = (SpokenCall.of(words, book) as? SpokenCall.Somebody)?.matches?.map { it.person.id }
    private fun number(words: String) = (SpokenCall.of(words, book) as? SpokenCall.Number)?.number

    @Test fun aNameInEnglish() {
        assertEquals(listOf(1L), who("call Sara"))
        assertEquals(listOf(1L), who("Call Sara Ali please"))
        assertEquals(listOf(4L), who("dial the Ahmad"))
    }

    @Test fun aNameInArabic() {
        for (words in listOf("اتصل بسارة", "اتصل على سارة", "كلم سارة", "اتصل ب سارة", "اتصل سارة")) assertEquals(words, listOf(2L), who(words))
        assertEquals("the letter belongs to the name", listOf(3L), who("كلم لينا"))
        assertEquals("the letter belongs to the name", listOf(6L), who("اتصل ببدر"))
        assertEquals(listOf(5L), who("اتصل بأحمد الرشيد"))
    }

    @Test fun aNumber() {
        assertEquals("0501234567", number("call 050 123 4567"))
        assertEquals("911", number("dial 911"))
        assertEquals("0501234567", number("اتصل على ٠٥٠١٢٣٤٥٦٧"))
        assertNull("one digit is no number", number("call 5"))
    }

    /** A song, a place or a question is not a call. */
    @Test fun otherWordsStayWhereTheyBelong() {
        for (words in listOf("call me maybe", "Sara", "call", "phone repair near me", "", "اتصل", "كلمات اغنية")) assertNull(words, SpokenCall.of(words, book))
    }
}

package com.headswap.desk.phone

import com.headswap.desk.voice.FieldWords

/** "Call Sara" in English and Arabic: whom the driver wants to call. */
internal object SpokenCall {
    private val verbs = "call dial phone ring telephone اتصل اتصال كلم دق رن هاتف".split(' ').mapTo(HashSet(), FieldWords::plain)
    private val fillers = "to up the please a ب ل لي على علي الى رقم جهه الرقم من فضلك لو سمحت".split(' ').mapTo(HashSet(), FieldWords::plain)

    sealed interface Wish
    data class Number(val number: String) : Wish
    data class Somebody(val matches: List<PhoneBook.Match>, val name: String) : Wish

    /** null if the words are no call, or if nobody in the contacts has such a name: "call me maybe" is a song. */
    fun of(words: String, book: PhoneBook): Wish? {
        val spoken = PhoneText.words(words)
        if (spoken.size < 2 || spoken.first() !in verbs) return null
        val said = spoken.drop(1)
        if (said.all { word -> word.all(Char::isDigit) || word in fillers }) {
            val number = PhoneText.number(words)
            return if (number.count(Char::isDigit) >= 2) Number(number) else null
        }
        val named = said.dropWhile { it in fillers }.filterNot { it == "please" }
        for (name in names(named)) {
            val matches = book.search(name)
            if (matches.isNotEmpty()) return Somebody(matches, name)
        }
        return null
    }

    /** Arabic joins "to" and the name: the first word may begin with a letter that does not belong to it. */
    private fun names(words: List<String>): List<String> {
        if (words.isEmpty()) return emptyList()
        val first = words.first()
        val forms = ArrayList<String>()
        forms += words.joinToString(" ")
        if (first.length > 2 && (first.startsWith("ب") || first.startsWith("ل"))) forms += (listOf(first.substring(1)) + words.drop(1)).joinToString(" ")
        return forms
    }
}

package com.headswap.desk.phone

/** One number of a person: as it is written, and what it is ("Mobile"). */
internal data class PersonNumber(val number: String, val kind: String, val preferred: Boolean = false)

internal data class Person(val id: Long, val name: String, val numbers: List<PersonNumber>, val photo: String? = null, val favorite: Boolean = false) {
    /** The one to call without a question: the only one, or the one marked as default on the phone. */
    val only: PersonNumber? get() = numbers.singleOrNull() ?: numbers.singleOrNull { it.preferred }
}

/** The contacts that have a number, in the order of their names. Kept in memory only, and only while the car shows them. */
internal class PhoneBook(val people: List<Person>) {
    private class Entry(val person: Person) {
        val words = PhoneText.words(person.name)
        val joined = words.joinToString("")
        // On a keypad Teh Marbuta stands with Teh, in a search it is the same as Heh.
        val keys = PhoneText.words(person.name.replace('ة', 'ت')).map { PhoneText.keys(it) }
        /** The whole name without its spaces, if every letter of it stands on a key. */
        val run = if (keys.all { it != null }) keys.joinToString("") else ""
        /** With the code of a country. */
        val abroad = person.numbers.map { PhoneText.number(it.number).let { plain -> plain.startsWith("+") || plain.startsWith("00") } }
        val digits = person.numbers.map { PhoneText.number(it.number).filter(Char::isDigit).let { plain -> if (plain.startsWith("00")) plain.drop(2) else plain } }
    }

    /** [number] is the one that matched, or null if the name did. */
    data class Match(val person: Person, val number: PersonNumber?)

    private val entries = people.map(::Entry)
    private val byTail = HashMap<String, Pair<Person, PersonNumber>>()
    private val byWhole = HashMap<String, Pair<Person, PersonNumber>>()

    val favorites: List<Person> = people.filter { it.favorite }

    init {
        for (person in people) for (number in person.numbers) {
            val plain = PhoneText.number(number.number)
            if (plain.isEmpty()) continue
            byWhole.putIfAbsent(plain, person to number)
            PhoneText.tail(plain)?.let { byTail.putIfAbsent(it, person to number) }
        }
    }

    fun find(number: String): Pair<Person, PersonNumber>? {
        val plain = PhoneText.number(number)
        if (plain.isEmpty()) return null
        return byWhole[plain] ?: PhoneText.tail(plain)?.let(byTail::get)
    }

    /**
     * Typed or spoken words. Every word has to begin a word of the name, in any order; the best answers stand first:
     * the whole name, then names that begin with the words. Digits are looked for in the numbers.
     */
    fun search(text: String, most: Int = Int.MAX_VALUE): List<Match> {
        val words = PhoneText.words(text)
        if (words.isEmpty()) return emptyList()
        val joined = words.joinToString("")
        val digits = PhoneText.number(text).filter(Char::isDigit)
        val numeric = digits.isNotEmpty() && text.none { it.isLetter() }
        val found = ArrayList<Pair<Int, Match>>()
        for (entry in entries) {
            val rank = when {
                numeric -> null
                entry.words == words || entry.joined == joined -> 0
                entry.joined.startsWith(joined) -> 1
                words.all { word -> entry.words.any { it.startsWith(word) } } -> 2
                // "Alrashid" is also found as "rashid", and "الرشيد" as "رشيد".
                words.all { word -> word.length >= 3 && entry.words.any { bare(it).startsWith(bare(word)) } } -> 3
                else -> null
            }
            if (rank != null) { found += rank to Match(entry.person, null); continue }
            if (numeric && digits.length >= 2) {
                val at = entry.digits.indexOfFirst { digits in it }
                if (at >= 0) found += (if (entry.digits[at].startsWith(digits)) 4 else 5) to Match(entry.person, entry.person.numbers[at])
            }
        }
        return found.sortedBy { it.first }.take(most).map { it.second }
    }

    /** What the digits on the keypad may stand for: the beginning of a word of a name, or a part of a number. */
    fun typed(digits: String, most: Int): List<Match> {
        val wanted = digits.filter(Char::isDigit)
        if (wanted.isEmpty() || digits.any { it == '*' || it == '#' }) return emptyList()
        // A 0 or a 1 in front is a number. Nobody types a name with it, as no letter stands on them.
        val name = digits.none { it == '+' || it == '0' || it == '1' }
        val found = ArrayList<Pair<Int, Match>>()
        for (entry in entries) {
            if (name) {
                val first = entry.keys.indexOfFirst { it != null && it.startsWith(wanted) }
                val across = first < 0 && entry.run.startsWith(wanted)
                if (first == 0 || across) { found += 0 to Match(entry.person, null); continue }
                if (first > 0) { found += 1 to Match(entry.person, null); continue }
            }
            val begins = entry.digits.indices.firstOrNull { begins(entry.digits[it], entry.abroad[it], wanted) }
            val at = begins ?: if (wanted.length >= 3) entry.digits.indexOfFirst { wanted in it } else -1
            if (at >= 0) found += (if (begins != null) 2 else 3) to Match(entry.person, entry.person.numbers[at])
        }
        return found.sortedBy { it.first }.take(most).map { it.second }
    }

    /** Who types 0501 also means +966 501: in its own country the same number begins with 0. */
    private fun begins(number: String, abroad: Boolean, wanted: String): Boolean {
        if (number.startsWith(wanted)) return true
        val own = wanted.removePrefix("0")
        return abroad && wanted.startsWith("0") && own.isNotEmpty() && !own.startsWith("0") && number.indexOf(own) in 1..3
    }

    private fun bare(word: String) = if (word.length > 4 && (word.startsWith("ال") || word.startsWith("al"))) word.substring(2) else word

    companion object { val EMPTY = PhoneBook(emptyList()) }
}

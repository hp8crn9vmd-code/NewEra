package com.headswap.desk.phone

/** One line of Android's call log. */
internal data class PastCall(val number: String, val kind: Kind, val at: Long, val seconds: Long, val cachedName: String = "", val hidden: Boolean = false,
    /** Its line in Android's list. */
    val id: Long = 0) {
    enum class Kind { INCOMING, OUTGOING, MISSED, DECLINED, VOICEMAIL }
    val missed get() = kind == Kind.MISSED
}

/** Calls with the same person that follow each other on one day are one row. */
internal class RecentCall(val calls: List<PastCall>, val person: Person?, val numberKind: String) {
    val latest get() = calls.first()
    val number get() = latest.number
    /** Hidden numbers cannot be called back. */
    val callable get() = !latest.hidden && number.any(Char::isDigit)
    fun title(readable: (String) -> String): String = when {
        latest.hidden -> "Private number"
        person != null -> person.name
        latest.cachedName.isNotBlank() -> latest.cachedName
        number.isBlank() -> "Unknown number"
        else -> readable(number)
    }
}

internal object CallHistory {
    /** Which calls the list shows. */
    enum class Show(val title: String) { ALL("All calls"), MISSED("Missed calls"), INCOMING("Incoming calls"), OUTGOING("Outgoing calls"), UNKNOWN("Not in contacts") }

    private fun shows(show: Show, call: PastCall, book: PhoneBook) = when (show) {
        Show.ALL -> true
        Show.MISSED -> call.missed
        Show.INCOMING -> call.kind == PastCall.Kind.INCOMING || call.kind == PastCall.Kind.DECLINED
        Show.OUTGOING -> call.kind == PastCall.Kind.OUTGOING
        Show.UNKNOWN -> call.hidden || book.find(call.number) == null
    }

    /** [calls] are in order, the latest first. [day] counts days in the time zone of the phone. */
    fun rows(calls: List<PastCall>, book: PhoneBook, show: Show = Show.ALL, day: (Long) -> Long): List<RecentCall> {
        val rows = ArrayList<RecentCall>()
        var group = ArrayList<PastCall>()
        fun close() {
            val first = group.firstOrNull() ?: return
            val known = if (first.hidden) null else book.find(first.number)
            rows += RecentCall(group, known?.first, known?.second?.kind.orEmpty())
            group = ArrayList()
        }
        for (call in calls) {
            if (!shows(show, call, book)) { close(); continue }
            val last = group.lastOrNull()
            if (last != null && !(together(last, call) && day(last.at) == day(call.at))) close()
            group.add(call)
        }
        close()
        return rows
    }

    /** A missed call never hides in a row of answered ones. */
    private fun together(one: PastCall, other: PastCall): Boolean = one.missed == other.missed && one.hidden == other.hidden &&
        (one.hidden || PhoneText.same(one.number, other.number))

    /** Whom the driver speaks with most, for a list of favorites that nobody has filled yet. */
    fun often(calls: List<PastCall>, book: PhoneBook, most: Int): List<Person> = calls.asSequence().filterNot { it.hidden || it.missed }
        .mapNotNull { book.find(it.number)?.first }.filterNot { it.favorite }.groupingBy { it }.eachCount()
        .filter { it.value >= 2 }.entries.sortedByDescending { it.value }.take(most).map { it.key }

    /** All calls with one number, for its page. */
    fun with(calls: List<PastCall>, numbers: List<String>, most: Int): List<PastCall> =
        calls.asSequence().filter { call -> !call.hidden && numbers.any { PhoneText.same(it, call.number) } }.take(most).toList()

    /** Callers that are not among the contacts, by a part of the number or of the name that the network told. Each once. */
    fun strangers(calls: List<PastCall>, book: PhoneBook, text: String, most: Int): List<RecentCall> {
        val digits = PhoneText.number(text).filter(Char::isDigit)
        val words = text.trim()
        if (words.isEmpty()) return emptyList()
        return calls.asSequence().filter { call -> !call.hidden && call.number.any(Char::isDigit) &&
            (digits.length >= 2 && words.none(Char::isLetter) && digits in PhoneText.number(call.number) || call.cachedName.contains(words, ignoreCase = true)) }
            .filter { book.find(it.number) == null }.distinctBy { PhoneText.tail(PhoneText.number(it.number)) ?: it.number }
            .take(most).map { RecentCall(listOf(it), null, "") }.toList()
    }
}

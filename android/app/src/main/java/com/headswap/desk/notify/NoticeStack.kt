package com.headswap.desk.notify

/**
 * The notifications of the card, like a pile of cards: the newest on top, and up and down lead through them. The pile may
 * change while the driver looks at it; the card in front stays the same as long as its notification is there.
 */
internal class NoticeStack {
    var items: List<Notice> = emptyList()
        private set
    var at = 0
        private set
    val now: Notice? get() = items.getOrNull(at)

    /** [first]: what has just come, and lies on top. Null: the driver wants to see them. */
    fun open(all: List<Notice>, first: Notice? = null) {
        val others = pile(all).filter { it.key != first?.key }
        items = listOfNotNull(first) + others
        at = 0
    }

    /** To this one, wherever it lies. False if the pile does not hold it. */
    fun show(key: String): Boolean {
        val place = items.indexOfFirst { it.key == key }
        if (place >= 0) at = place
        return place >= 0
    }

    /** False if nothing is left. */
    fun update(all: List<Notice>): Boolean {
        val before = now
        val fresh = pile(all)
        // What slid in may be one that the pile does not hold by itself, such as a running download.
        val kept = before?.takeIf { one -> fresh.none { it.key == one.key } }?.let { one -> all.firstOrNull { it.key == one.key } }
        items = listOfNotNull(kept) + fresh
        val same = items.indexOfFirst { it.key == before?.key }
        at = if (same >= 0) same else at.coerceIn(0, maxOf(0, items.size - 1))
        return items.isNotEmpty()
    }

    fun can(by: Int) = at + by in items.indices
    fun move(by: Int): Boolean { if (!can(by)) return false; at += by; return true }

    companion object {
        /** Silent ones and those that stay by themselves, such as a download, are in the list only. */
        fun pile(all: List<Notice>): List<Notice> = NoticeRules.groups(all).flatten().filter { !it.silent && it.clearable }
            .sortedWith(compareByDescending<Notice> { it.time }.thenBy { it.key })
    }
}

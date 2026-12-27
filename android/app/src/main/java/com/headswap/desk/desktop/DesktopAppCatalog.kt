package com.headswap.desk.desktop

import com.newera.launcher.core.AppSearch
import java.text.Collator
import java.util.Locale

/** Launchable components, not packages: one package can expose more than one real app entry. */
internal object DesktopAppCatalog {
    data class Entry(
        val packageName: String,
        val className: String,
        val label: String,
        val enabled: Boolean = true,
        val exported: Boolean = true,
    ) {
        val key: String get() = "$packageName/$className"
    }

    fun select(entries: List<Entry>, ownPackage: String, locale: Locale = Locale.ENGLISH): List<Entry> {
        val collator = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
        return entries.asSequence()
            .filter { it.enabled && it.exported && it.packageName.isNotBlank() && it.className.isNotBlank() && it.packageName != ownPackage }
            .map { it.copy(label = it.label.trim().ifEmpty { it.packageName }) }
            .distinctBy { it.key }
            .sortedWith { a, b -> collator.compare(a.label, b.label).takeIf { it != 0 } ?: a.key.compareTo(b.key) }
            .toList()
    }

    /** What an app is for while driving. The order is the order on the car screen. */
    enum class Role { NAVIGATION, PHONE, MUSIC, MESSAGES }

    /** Apps for the road come first and keep their place. Everything else stays in alphabetical order. */
    fun drivingFirst(entries: List<Entry>, roles: Map<String, Role>): List<Entry> =
        entries.sortedBy { roles[it.packageName]?.ordinal ?: Role.entries.size }

    /** One app for each purpose that no pinned app covers yet, for a dock that has not learned any habits. */
    fun starters(entries: List<Entry>, roles: Map<String, Role>, pinned: List<Entry>): List<Entry> {
        val covered = pinned.mapNotNull { roles[it.packageName] }.toSet()
        return entries.filter { it !in pinned && roles[it.packageName].let { role -> role != null && role !in covered } }
            .distinctBy { roles[it.packageName] }
    }

    class Search(entries: List<Entry>) {
        private val indexed = entries.map { it to AppSearch.index(it.label, it.packageName) }

        fun results(query: AppSearch.Query): List<Entry> =
            indexed.mapNotNull { (entry, text) -> entry.takeIf { query.matchesIndexed(text) } }
    }

    /** Never launch onto the phone, an unrelated external display, or an already retired display. */
    fun ownsDisplay(currentDisplayId: Int, activeDisplayId: Int): Boolean =
        currentDisplayId > 0 && currentDisplayId == activeDisplayId
}

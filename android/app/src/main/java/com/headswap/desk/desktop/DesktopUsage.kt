package com.headswap.desk.desktop

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.abs
import kotlin.math.pow

/**
 * Learns which apps are opened on the car screen and at what time, to offer them in the dock.
 * Only component names and minutes are kept, in this app's private storage. Nothing is sent anywhere.
 * Times are local minutes, so an hour of the day means the same to the driver after a time change.
 */
internal class DesktopUsage(
    private val read: () -> String?,
    private val write: (String) -> Unit,
) {
    private constructor(prefs: SharedPreferences) : this(
        { prefs.getString("launches", null) },
        { value -> prefs.edit().putString("launches", value).apply() },
    )

    constructor(context: Context) : this(context.getSharedPreferences("desktop_usage", Context.MODE_PRIVATE))

    private data class Launch(val key: String, val minute: Long)

    private val launches = ArrayList<Launch>()
    private val rejected = LinkedHashSet<String>()

    init {
        for (line in read().orEmpty().lineSequence()) {
            val value = line.substringBefore(' ')
            val key = line.substringAfter(' ', "")
            if (key.isBlank()) continue
            if (value == REJECTED) rejected.add(key)
            else value.toLongOrNull()?.let { launches.add(Launch(key, it)) }
        }
    }

    fun opened(key: String, now: Long) {
        // Going back and forth between two apps is one use of each, not ten.
        launches.removeAll { it.key == key && now - it.minute in 0 until SAME_USE_MINUTES }
        launches.add(Launch(key, now))
        while (launches.size > LIMIT) launches.removeAt(0)
        save()
    }

    /** The driver does not want this app offered. Pinning it later allows it again. */
    fun reject(key: String) { if (rejected.add(key)) save() }
    fun allow(key: String) { if (rejected.remove(key)) save() }

    /**
     * The app used last comes first, for a quick way back. The others are those opened most often around this time
     * of day in the last weeks. [starters] fill the free places until the driver's habits are known.
     */
    fun suggest(available: List<String>, pinned: Collection<String>, starters: List<String>, count: Int, now: Long): List<String> {
        if (count <= 0) return emptyList()
        val candidates = available.toSet() - pinned.toSet() - rejected
        val known = launches.filter { it.key in candidates && it.minute <= now }
        val last = known.lastOrNull()?.takeIf { now - it.minute < RECENT_MINUTES }?.key
        val learned = known.groupBy { it.key }
            .mapValues { (_, uses) -> uses.sumOf { weight(it.minute, now) } }
            .entries.sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key }).map { it.key }
        return (listOfNotNull(last) + learned + starters.filter { it in candidates }).distinct().take(count)
    }

    private fun weight(minute: Long, now: Long): Double {
        val apart = abs(Math.floorMod(minute, DAY) - Math.floorMod(now, DAY))
        val sameTime = when (minOf(apart, DAY - apart)) {
            in 0..90 -> 1.0
            in 91..180 -> .5
            else -> .2
        }
        return sameTime * .5.pow((now - minute) / (14.0 * DAY))
    }

    private fun save() = write((rejected.map { "$REJECTED $it" } + launches.map { "${it.minute} ${it.key}" }).joinToString("\n"))

    companion object {
        private const val DAY = 24 * 60L
        private const val SAME_USE_MINUTES = 15L
        private const val RECENT_MINUTES = 12 * 60L
        private const val LIMIT = 200
        private const val REJECTED = "-"

        /** An app that stays in the dock keeps its place, so the driver finds it without looking for it. */
        fun <T> keepPlaces(shown: List<T>, next: List<T>): List<T> {
            val result = arrayOfNulls<Any?>(next.size)
            val waiting = next.toMutableList()
            shown.forEachIndexed { index, item -> if (index < result.size && waiting.remove(item)) result[index] = item }
            @Suppress("UNCHECKED_CAST")
            return result.map { it ?: waiting.removeAt(0) } as List<T>
        }
    }
}

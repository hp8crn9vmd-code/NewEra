package com.headswap.desk.desktop

import android.content.Context
import com.newera.launcher.core.HomeOrder

/**
 * The apps that the person has put on the empty desktop: up to six, in reading order. They close up as long as nobody
 * has put one beside a free place, as on Home of the launcher. An app that is not there at the moment, because it is
 * updated, keeps its place until the person changes something.
 */
internal class DesktopSpots(private val read: () -> String?, private val write: (String) -> Unit) {
    constructor(context: Context) : this({ prefs(context).getString(KEY, null) }, { prefs(context).edit().putString(KEY, it).apply() })

    /** What stands on each place, null for a free one. */
    fun places(catalog: List<DesktopAppCatalog.Entry>): List<DesktopAppCatalog.Entry?> {
        val available = catalog.associateBy { it.key }
        return order(catalog).let { order -> List(COUNT) { place -> order.at(place)?.let(available::get) } }
    }

    fun has(key: String) = key in lines().drop(1)

    /** The person lets go of an app over a place, and there it stays. */
    fun drop(catalog: List<DesktopAppCatalog.Entry>, key: String, place: Int) = change(catalog) { it.drop(key, place); true }

    /** On the first free place. False if there is none. */
    fun add(catalog: List<DesktopAppCatalog.Entry>, key: String): Boolean {
        val order = order(catalog)
        return order.add(key).also { if (it) save(order, arranged()) }
    }

    /** Instead of the app that stands there. */
    fun replace(catalog: List<DesktopAppCatalog.Entry>, key: String, place: Int) = change(catalog) { it.set(place, key); arranged() }

    fun remove(catalog: List<DesktopAppCatalog.Entry>, key: String) = change(catalog) { it.remove(key); arranged() }

    private fun change(catalog: List<DesktopAppCatalog.Entry>, action: (HomeOrder) -> Boolean) {
        val order = order(catalog)
        save(order, action(order))
    }

    private fun lines() = read().orEmpty().split("\n")
    private fun arranged() = lines().first() == ARRANGED

    private fun order(catalog: List<DesktopAppCatalog.Entry>): HomeOrder {
        val stored = lines().drop(1)
        val order = HomeOrder(List(COUNT) { place -> stored.getOrNull(place)?.takeIf { key -> catalog.any { it.key == key } } })
        if (!arranged()) order.closeGaps()
        return order
    }

    private fun save(order: HomeOrder, arranged: Boolean) {
        if (!arranged) order.closeGaps()
        write((listOf(if (arranged && order.gaps()) ARRANGED else "") + List(COUNT) { order.at(it).orEmpty() }).joinToString("\n"))
    }

    companion object {
        const val COUNT = 6
        private const val KEY = "desktop_apps"
        private const val ARRANGED = "arranged"
        private fun prefs(context: Context) = context.getSharedPreferences("android_desktop_rail", Context.MODE_PRIVATE)
    }
}

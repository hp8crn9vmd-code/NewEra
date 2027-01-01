package com.headswap.desk.desktop

import org.junit.Assert.*
import org.junit.Test

class DesktopSpotsTest {
    private val catalog = "abcdefgh".map { DesktopAppCatalog.Entry("app.$it", "Main", it.toString()) }
    private var saved: String? = null
    private fun open() = DesktopSpots({ saved }, { saved = it })
    private fun key(app: Char) = catalog.first { it.label == app.toString() }.key
    private fun shown(from: List<DesktopAppCatalog.Entry> = catalog) = open().places(from).joinToString("") { it?.label ?: "." }

    @Test fun theDesktopIsEmptyUntilSomeoneFillsIt() {
        assertEquals("......", shown())
        assertNull("And nothing is written for it", saved)
    }

    @Test fun sixAppsStandSideBySide() {
        for (app in "abcdef") assertTrue(open().add(catalog, key(app)))
        assertEquals("abcdef", shown())
        assertFalse("There is no seventh place", open().add(catalog, key('g')))
        assertTrue("This one is there already", open().add(catalog, key('a')))
        open().replace(catalog, key('g'), 2)
        assertEquals("abgdef", shown())
        open().remove(catalog, key('b'))
        assertEquals("No hole is left", "agdef.", shown())
        assertTrue(open().has(key('g')))
        assertFalse(open().has(key('b')))
    }

    @Test fun theyStandWhereThePersonPutsThem() {
        for (app in "abc") open().add(catalog, key(app))
        open().drop(catalog, key('a'), 5)
        assertEquals(".bc..a", shown())
        open().drop(catalog, key('b'), 2)
        assertEquals("Two change places", ".cb..a", shown())
        open().drop(catalog, key('h'), 2)
        assertEquals("From the list: the one that stood there goes on", "bch..a", shown())
        open().remove(catalog, key('c'))
        assertEquals("The arrangement stays", "b.h..a", shown())
        open().add(catalog, key('d'))
        assertEquals("bdh..a", shown())
    }

    /** An update takes an app away for a moment. */
    @Test fun anAppComesBackToItsPlace() {
        for (app in "abc") open().add(catalog, key(app))
        open().drop(catalog, key('a'), 4)
        val without = catalog.filter { it.label != "a" }
        assertEquals(".bc...", shown(without))
        assertEquals(".bc.a.", shown())
        open().add(without, key('d'))
        assertEquals("The person has used its place in the meantime", "dbc...", shown())
    }
}

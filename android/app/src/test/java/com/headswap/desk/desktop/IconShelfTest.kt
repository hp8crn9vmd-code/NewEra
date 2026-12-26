package com.headswap.desk.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IconShelfTest {
    private val shelf = IconShelf<String>().apply {
        replace(mapOf("maps/.Main" to "m1", "maps/.Lite" to "m2", "music/.Main" to "p1"), 96, emptySet())
    }

    @Test
    fun comingBackDrawsNoIconAgain() = assertEquals(setOf("maps/.Main", "maps/.Lite", "music/.Main"), shelf.reusable(96).keys)

    @Test
    fun onlyTheIconsOfAChangedAppAreDrawnAgain() {
        shelf.packageChanged("maps")
        assertEquals(setOf("music/.Main"), shelf.reusable(96).keys)
        assertEquals("the old one stays on the screen until the new one is ready", "m1", shelf["maps/.Main"])

        shelf.replace(mapOf("maps/.Main" to "m3", "music/.Main" to "p1"), 96, emptySet())
        assertEquals(setOf("maps/.Main", "music/.Main"), shelf.reusable(96).keys)
        assertEquals("m3", shelf["maps/.Main"])
        assertNull("a removed app leaves no picture in memory", shelf["maps/.Lite"])
    }

    @Test
    fun aFailedIconIsAskedForAgain() {
        shelf.replace(mapOf("maps/.Main" to "default", "music/.Main" to "p1"), 96, setOf("maps/.Main"))
        assertEquals("default", shelf["maps/.Main"])
        assertEquals(setOf("music/.Main"), shelf.reusable(96).keys)
    }

    @Test
    fun anotherSizeDrawsAllAgain() = assertEquals(emptyMap<String, String>(), shelf.reusable(192))
}

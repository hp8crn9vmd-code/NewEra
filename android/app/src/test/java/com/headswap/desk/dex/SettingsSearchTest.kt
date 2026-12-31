package com.headswap.desk.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    private val connection = SettingsSearch.terms("Connection usb cable wifi wireless bluetooth pairing")
    private fun finds(query: String, terms: List<String> = connection) = SettingsSearch.matches(terms, query)

    @Test fun aPageIsFoundWhileTheWordIsStillTyped() {
        for (query in listOf("", "  ", "c", "conn", "Connection", "USB", "  WI-FI   cable ", "wi-", "pair")) assertTrue(query, finds(query))
        for (query in listOf("sound", "usb sound", "able", "xyz123")) assertFalse(query, finds(query))
    }

    @Test fun oneWordMayBeWrittenAsTwo() {
        assertTrue(finds("wi fi"))
        assertTrue(finds("blue tooth"))
        assertFalse(finds("wi sound"))
    }

    @Test fun theMiddleOfAWordIsNoResult() {
        assertFalse(finds("ad", SettingsSearch.terms("Your car head unit download")))
        assertTrue(finds("down", SettingsSearch.terms("Your car head unit download")))
    }

    @Test fun aSearchNamesTheSettingsThatItFound() {
        val picture = listOf("Resolution", "Interface size (DPI)", "Video quality", "App scaling")
        assertEquals(listOf("Resolution"), SettingsSearch.found(picture, "res"))
        assertEquals(listOf("Interface size (DPI)"), SettingsSearch.found(picture, "size"))
        assertEquals(listOf("Interface size (DPI)"), SettingsSearch.found(picture, "dpi"))
        assertEquals(emptyList<String>(), SettingsSearch.found(picture, "picture"))
        // Without a query the page shows its state again.
        assertEquals(emptyList<String>(), SettingsSearch.found(picture, " "))
    }

    @Test fun rowsGiveTheirRoomToTheWordsOnlyWhereItIsShort() {
        assertFalse(RowSpace.narrow(360, 1f))
        assertFalse(RowSpace.narrow(412, 1.3f))
        assertFalse(RowSpace.narrow(320, 1f))
        assertTrue(RowSpace.narrow(320, 1.3f))
        assertTrue(RowSpace.narrow(360, 1.3f))
        // Android does not always tell the width.
        assertFalse(RowSpace.narrow(0, 1f))
    }

    @Test fun signsBetweenWordsDoNotCount() {
        assertEquals(listOf("wifi", "usb", "dex"), SettingsSearch.terms("Wi-Fi, USB / DeX"))
    }
}

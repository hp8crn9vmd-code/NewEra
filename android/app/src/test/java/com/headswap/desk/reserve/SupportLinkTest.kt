package com.headswap.desk.reserve

import java.io.File
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportLinkTest {
    @Test fun nobodyIsOfferedAnAdAfterTurningAdsOffOrWithTheCar() {
        assertTrue(SupportLink.offered(adsAllowed = true, carInvolved = false))
        assertFalse(SupportLink.offered(adsAllowed = false, carInvolved = false))
        assertFalse(SupportLink.offered(adsAllowed = true, carInvolved = true))
        assertFalse(SupportLink.offered(adsAllowed = false, carInvolved = true))
    }

    /** What the browser sends is what every website learns. NewEra adds nothing about the person or the phone. */
    @Test fun thePagesAreSafeAndCarryNothingAboutThePhone() {
        for (page in listOf(SupportLink.PAGE, SupportLink.PRIVACY)) URI(page).run {
            assertEquals("https", scheme)
            assertEquals(null, query)
            assertEquals(null, fragment)
            assertEquals(null, userInfo)
        }
    }

    /** One place opens the page, and it is the answer to the question. Whatever else opened it would be an ad by itself. */
    @Test fun onlyTheQuestionOpensThePage() {
        val sources = File("src/main/java").walkTopDown().filter { it.extension == "kt" || it.extension == "java" }.toList()
        assertEquals(listOf("SupportLink.kt"), sources.filter { "SupportLink.PAGE" in it.readText() || "asiafilm.org" in it.readText() }.map(File::getName))
        val calls = sources.flatMap { file -> file.readLines().filter { "SupportLink.open(" in it }.map { file.name to it.trim() } }
        assertEquals(1, calls.size)
        assertEquals("ReservePanel.kt", calls.single().first)
        assertTrue(calls.single().second.startsWith(".setPositiveButton(\"Open the ad\")"))
    }
}

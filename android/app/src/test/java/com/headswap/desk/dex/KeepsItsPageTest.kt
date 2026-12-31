package com.headswap.desk.dex

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Android starts a page again after every change that it does not name. Another wallpaper is such a change (assetsPaths), and
 * so is a keyboard or a remote control that connects. None of them alters a page of NewEra, so none may take one off the
 * screen of the car, interrupt the activation or light up a phone that is black.
 */
class KeepsItsPageTest {
    private val harmless = setOf("assetsPaths", "colorMode", "keyboard", "keyboardHidden", "navigation", "touchscreen")

    private fun pages(path: String): Map<String, Set<String>> =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path)).getElementsByTagName("activity").let { list ->
            (0 until list.length).map { list.item(it) as Element }.associate {
                it.getAttribute("android:name") to it.getAttribute("android:configChanges").split('|').filter(String::isNotEmpty).toSet()
            }
        }

    @Test fun theCarTheActivationAndTheBlackPagesGoOn() {
        val pages = pages("src/main/AndroidManifest.xml") + pages("../launcher/src/main/AndroidManifest.xml")
        for (name in listOf(".desktop.AndroidDesktopActivity", ".desktop.DriveDeckFullscreenActivity", ".desktop.NotificationFullscreenActivity",
            "com.newera.launcher.LauncherActivity", ".dex.DexSetupActivity", ".dex.DesktopWizardActivationActivity",
            ".dex.PhoneSleepCoverActivity", ".dex.PhonePanelWakeActivity")) {
            assertTrue("$name is in the manifest", name in pages)
            assertEquals(name, emptySet<String>(), harmless - pages.getValue(name))
        }
    }

    /** They show nothing that could change, and whoever turns the phone or its language does not ask for its light. */
    @Test fun nothingStartsTheBlackPagesAgain() {
        val all = harmless + setOf("density", "fontScale", "fontWeightAdjustment", "layoutDirection", "locale", "orientation", "screenLayout",
            "screenSize", "smallestScreenSize", "uiMode")
        for (name in listOf(".dex.PhoneSleepCoverActivity", ".dex.PhonePanelWakeActivity"))
            assertEquals(name, emptySet<String>(), all - pages("src/main/AndroidManifest.xml").getValue(name))
    }

    /** Sizes, words and colours of day and night are chosen when these pages are built. */
    @Test fun whatAltersAPageStillBuildsItAnew() {
        for (name in listOf(".desktop.AndroidDesktopActivity", ".dex.DexSetupActivity"))
            assertEquals(name, emptySet<String>(), setOf("density", "fontScale", "locale", "uiMode") intersect pages("src/main/AndroidManifest.xml").getValue(name))
    }
}

package com.headswap.desk.component

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The launcher inside this app is opened by name, so its name and its place in the manifest have to stay right. */
class BuiltInLauncherTest {
    private val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("../launcher/src/main/AndroidManifest.xml")).documentElement
    private val screens = manifest.getElementsByTagName("activity").let { list -> (0 until list.length).map { list.item(it) as Element } }
    private fun Element.value(name: String) = getAttribute("android:$name")

    @Test fun theNamedScreenExists() {
        assertEquals(1, screens.count { it.value("name") == DesktopComponentPolicy.BUILT_IN_ACTIVITY })
        Class.forName(DesktopComponentPolicy.BUILT_IN_ACTIVITY, false, javaClass.classLoader)
    }

    @Test fun otherAppsCannotOpenIt() {
        screens.forEach { assertEquals(it.value("name"), "false", it.value("exported")) }
        assertEquals("no icon of its own on the phone", 0, screens.sumOf { it.getElementsByTagName("intent-filter").length })
    }

    /** One process for both screens, because they share a settings file, and not the one that talks to the car. */
    @Test fun aFaultThereDoesNotEndTheConnection() =
        assertEquals(setOf(":launcher"), screens.map { it.value("process") }.toSet())

    @Test fun itStaysOnTheCarScreen() {
        val car = screens.single { it.value("name") == DesktopComponentPolicy.BUILT_IN_ACTIVITY }
        assertEquals("singleTop", car.value("launchMode"))
        assertTrue(DesktopComponentPolicy.supportsIsolatedTask(ActivityInfo.LAUNCH_SINGLE_TOP, ActivityInfo.DOCUMENT_LAUNCH_NONE,
            car.value("allowTaskReparenting") == "true"))
        assertEquals("none", car.value("documentLaunchMode"))
        assertTrue(car.value("taskAffinity").endsWith(".launcher"))
    }

    /** The weather works with a town the user names. */
    @Test fun itAsksForNoLocation() {
        val list = manifest.getElementsByTagName("uses-permission")
        val asked = (0 until list.length).map { (list.item(it) as Element).value("name") }
        assertEquals(setOf("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE"), asked.toSet())
    }

    /** Installed panels keep the strict rule: another package, another user id. */
    @Test fun theExceptionIsNotForInstalledPanels() =
        assertFalse(DesktopComponentPolicy.acceptsOwner("com.newera.app", "com.newera.app", 10110, 10110, true, null, setOf("com.newera.app")))
}

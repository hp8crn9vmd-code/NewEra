package com.headswap.desk.ui

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The user plugs in one cable; what the car speaks is NewEra's business. */
class HeadUnitRecognitionTest {
    private data class Entry(val manufacturer: String, val model: String, val version: String?)

    private val filter = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/res/xml/accessory_filter.xml")).getElementsByTagName("usb-accessory").let { nodes ->
            (0 until nodes.length).map { nodes.item(it).attributes }.map { a ->
                fun value(name: String) = a.getNamedItem(name)?.nodeValue
                Entry(value("manufacturer")!!, value("model")!!, value("version"))
            }
        }

    @Test fun androidOpensNewEraForEveryHeadUnitItCanSpeakTo() {
        assertEquals(setOf(HeadUnitKind.CARLIFE, HeadUnitKind.CARLINK),
            filter.map { UsbAccessoryPolicy.kind(it.manufacturer, it.model, it.version) }.toSet())
        assertEquals(3, filter.size)
    }

    @Test fun oneScreenAnswersEveryCable() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertEquals(1, Regex("""<action android:name="android.hardware.usb.action.USB_ACCESSORY_ATTACHED"""").findAll(manifest).count())
        assertFalse(File("src/main/res/xml/carlink_accessory_filter.xml").exists())
    }

    @Test fun carLinkIsRecognisedByItsExactIdentity() {
        assertEquals(HeadUnitKind.CARLINK, UsbAccessoryPolicy.kind("ICCOA", "CarLink", "1.0.0"))
        assertNull(UsbAccessoryPolicy.kind("ICCOA", "CarLink", "2.0.0"))
        assertNull(UsbAccessoryPolicy.kind("ICCOA", "CarLink", null))
        assertNull(UsbAccessoryPolicy.kind(null, null, null))
    }

    @Test fun anotherDeviceIsExplainedInsteadOfWaitedFor() {
        assertNull(UsbAccessoryPolicy.kind("Android", "Android Auto", "2.0.1"))
        assertTrue(UsbAccessoryPolicy.otherHint("Android", "Android Auto").contains("Android Auto"))
        assertTrue(UsbAccessoryPolicy.otherHint("ICCOA", "CarLink").contains("version"))
        assertTrue(UsbAccessoryPolicy.otherHint("Printer", null).contains("not a CarLife or CarLink"))
    }
}

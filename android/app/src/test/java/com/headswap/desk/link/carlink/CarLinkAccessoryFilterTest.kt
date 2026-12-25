package com.headswap.desk.link.carlink

import com.headswap.desk.ui.UsbAccessoryPolicy
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarLinkAccessoryFilterTest {
    @Test fun carLinkAndCarLifeCablesNeverOpenEachOthersScreen() {
        assertFalse(UsbAccessoryPolicy.accepts("ICCOA", "CarLink"))
        val carLink = File("src/main/res/xml/carlink_accessory_filter.xml").readText()
        assertTrue(carLink.contains("""manufacturer="ICCOA" model="CarLink" version="1.0.0""""))
        assertFalse(carLink.contains("CarLife"))
        assertFalse(File("src/main/res/xml/accessory_filter.xml").readText().contains("ICCOA"))
    }
}

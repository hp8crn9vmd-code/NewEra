package org.aionlink.iccoa

import org.junit.Assert.*
import org.junit.Test

/** Synthetic format examples, not receiver replies or interoperability fixtures. */
class UsbMuxTest {
    @Test fun startupMatchesDocumentedByteLayout() {
        val (h,b) = UsbChannelStartup.request(7236)
        assertArrayEquals(byteArrayOf(0,0,0,1,0,0,0,10),h)
        assertArrayEquals(byteArrayOf(0,0,28,68,-1,-1,-1,-1,1,2),b)
    }
    @Test fun unknownAccessoriesAndPortsDoNotTriggerObservedBootstrap() {
        assertFalse(UsbAccessoryIdentity.isObservedIccoa("ICCOA","CarLink","2.0"))
        assertFalse(UsbAccessoryIdentity.isObservedIccoa("Carbit","CarbitDriverModel","1.0"))
        assertTrue(UsbAccessoryIdentity.isObservedIccoa("ICCOA","CarLink","1.0.0"))
        try { UsbChannelStartup.request(9999); fail("unobserved request") } catch (_: IllegalArgumentException) { }
    }
}

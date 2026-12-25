package com.headswap.desk.link.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WirelessConnectionPolicyTest {
    @Test fun automaticSelectsUsbFirstAndOnlyFallsBackToAConfiguredCar() {
        assertEquals(CarLifeConnectionMode.USB, WirelessConnectionPolicy.selectedTransport(CarLifeConnectionMode.AUTO, true, true))
        assertEquals(CarLifeConnectionMode.USB, WirelessConnectionPolicy.selectedTransport(CarLifeConnectionMode.AUTO, false, false))
        assertEquals(CarLifeConnectionMode.WIFI, WirelessConnectionPolicy.selectedTransport(CarLifeConnectionMode.AUTO, false, true))
        assertEquals(CarLifeConnectionMode.WIFI, WirelessConnectionPolicy.selectedTransport(CarLifeConnectionMode.WIFI, true, true))
        assertEquals(CarLifeConnectionMode.USB, WirelessConnectionPolicy.selectedTransport(CarLifeConnectionMode.USB, false, true))
    }

    @Test fun anAttachedCableMayReplaceWirelessOnlyAfterExplicitAutomaticSelectionAndUsbGrant() {
        assertTrue(WirelessConnectionPolicy.mayHandoffToUsb(CarLifeConnectionMode.AUTO, true, true, true))
        assertFalse(WirelessConnectionPolicy.mayHandoffToUsb(CarLifeConnectionMode.WIFI, true, true, true))
        assertFalse(WirelessConnectionPolicy.mayHandoffToUsb(CarLifeConnectionMode.AUTO, true, true, false))
        assertFalse(WirelessConnectionPolicy.mayHandoffToUsb(CarLifeConnectionMode.AUTO, false, true, true))
        assertFalse(WirelessConnectionPolicy.mayHandoffToUsb(CarLifeConnectionMode.AUTO, true, false, true))
    }

    /** Automatic is only the cable until the user has set up a wireless head unit. */
    @Test fun automaticIsTheDefaultAndStartsNothingWirelessByItself() {
        val mode = WirelessConnectionPolicy.savedMode(null, false)
        assertEquals(CarLifeConnectionMode.AUTO, mode)
        assertEquals(CarLifeConnectionMode.USB, WirelessConnectionPolicy.selectedTransport(mode, compatibleUsb = false, configuredCar = false))
        assertEquals(CarLifeConnectionMode.USB, WirelessConnectionPolicy.offered(mode, configuredCar = false))
        assertEquals(CarLifeConnectionMode.AUTO, WirelessConnectionPolicy.offered(mode, configuredCar = true))
        assertEquals(CarLifeConnectionMode.WIFI, WirelessConnectionPolicy.offered(CarLifeConnectionMode.WIFI, configuredCar = false))
        assertFalse(WirelessConnectionPolicy.fallbackAfterUsb(mode, configuredCar = false, bluetoothAuto = false))
    }

    @Test fun aSavedChoiceIsKept() {
        assertEquals(CarLifeConnectionMode.USB, WirelessConnectionPolicy.savedMode("USB", false))
        assertEquals(CarLifeConnectionMode.WIFI, WirelessConnectionPolicy.savedMode(null, true))
        assertEquals(CarLifeConnectionMode.AUTO, WirelessConnectionPolicy.savedMode("AUTO", false))
        assertEquals(CarLifeConnectionMode.AUTO, WirelessConnectionPolicy.savedMode("unknown", false))
        assertFalse(WirelessConnectionPolicy.fallbackAfterUsb(CarLifeConnectionMode.AUTO, false, false))
        assertTrue(WirelessConnectionPolicy.fallbackAfterUsb(CarLifeConnectionMode.AUTO, true, false))
        assertFalse(WirelessConnectionPolicy.fallbackAfterUsb(CarLifeConnectionMode.USB, true, true))
    }

    @Test fun lateConnectionCannotReviveStoppedSessionOrReplaceUsb() {
        assertTrue(WirelessConnectionPolicy.acceptAttempt(7, 7, false, false))
        assertFalse(WirelessConnectionPolicy.acceptAttempt(7, 8, false, false))
        assertFalse(WirelessConnectionPolicy.acceptAttempt(7, 7, true, false))
        assertFalse(WirelessConnectionPolicy.acceptAttempt(7, 7, false, true))
    }

    @Test fun usbDetachRetainsOnlyPreviouslyChosenNearbyCar() {
        assertTrue(WirelessConnectionPolicy.retainAutoAfterUsbDetach(true, true, true))
        assertFalse(WirelessConnectionPolicy.retainAutoAfterUsbDetach(false, true, true))
        assertFalse(WirelessConnectionPolicy.retainAutoAfterUsbDetach(true, false, true))
        assertFalse(WirelessConnectionPolicy.retainAutoAfterUsbDetach(true, true, false))
    }
}

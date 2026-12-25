package com.headswap.desk.reserve

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceAdSignalsTest {
    @Test fun advertisingIdStateNamesDeletedLimitedAndAvailable() {
        val deleted = "Deleted or blocked on this phone (all zeros)"
        assertEquals(deleted, DeviceAdSignals.adIdState("00000000-0000-0000-0000-000000000000", false))
        assertEquals(deleted, DeviceAdSignals.adIdState(null, false))
        assertEquals(deleted, DeviceAdSignals.adIdState("", true))
        assertEquals("Limited (opted out of ad personalization)",
            DeviceAdSignals.adIdState("38400000-8cf0-11bd-b23e-10b96e40000d", true))
        assertEquals("Available", DeviceAdSignals.adIdState("38400000-8cf0-11bd-b23e-10b96e40000d", false))
    }
}

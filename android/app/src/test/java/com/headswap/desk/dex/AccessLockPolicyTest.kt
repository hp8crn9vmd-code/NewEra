package com.headswap.desk.dex

import com.headswap.desk.dex.AccessLockPolicy.Lock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessLockPolicyTest {
    private fun lock(activating: Boolean = false, connected: Boolean = false, busy: Boolean = false, asking: Boolean = false) =
        AccessLockPolicy.lock(activating, connected, busy, asking)

    @Test fun whatHoldsTheSettingsIsNamed() {
        assertEquals(Lock.NONE, lock())
        assertEquals(Lock.CONNECTED, lock(connected = true, busy = true))
        assertEquals("the page is busy because of the activation", Lock.ACTIVATING, lock(activating = true, busy = true))
        assertEquals(Lock.ASKING, lock(asking = true, busy = true))
        assertEquals(Lock.BUSY, lock(busy = true))
    }

    @Test fun noLockIsSilent() {
        for (lock in Lock.entries.filter { it != Lock.NONE }) assertTrue(lock.name, lock.why.isNotBlank() && lock.beforeAnUpdate.isNotBlank())
        assertEquals("", Lock.NONE.why)
    }
}

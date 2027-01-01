package com.headswap.desk.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VdmHostKeeperPolicyTest {
    @Test fun triesAFewTimesWithLongerPausesAndThenWaitsForAPerson() {
        val pauses = generateSequence(0) { it + 1 }.map(VdmHostKeeperPolicy::pauseMs).takeWhile { it != null }.map { it!! }.toList()
        assertEquals(4, pauses.size)
        assertEquals(pauses.sorted(), pauses)
        assertTrue("debugging has to start first", pauses.first() >= 2_000)
        assertNull(VdmHostKeeperPolicy.pauseMs(pauses.size))
    }

    @Test fun needsNoNetworkWithTheAllowedPort() {
        assertTrue(VdmHostKeeperPolicy.reachable(localPort = true, debuggingOnWifi = false))
        assertTrue(VdmHostKeeperPolicy.reachable(localPort = false, debuggingOnWifi = true))
        assertFalse(VdmHostKeeperPolicy.reachable(localPort = false, debuggingOnWifi = false))
    }

    @Test fun isReadyOnlyWhereTheHostRanBeforeAndThePortAnswers() {
        assertTrue(VdmHostKeeperPolicy.returns(hadHost = true, localPort = true, portRefused = false))
        assertFalse("never seen on this phone", VdmHostKeeperPolicy.returns(hadHost = false, localPort = true, portRefused = false))
        assertFalse("needs Wi-Fi", VdmHostKeeperPolicy.returns(hadHost = true, localPort = false, portRefused = false))
        assertFalse(VdmHostKeeperPolicy.returns(hadHost = true, localPort = true, portRefused = true))
    }

    @Test fun theQuestionWaitsForAQuietMoment() {
        assertTrue(DriveWithoutWifi.asks(paired = true, active = true, reachable = true, busy = false))
        assertFalse(DriveWithoutWifi.asks(paired = false, active = true, reachable = true, busy = false))
        assertFalse(DriveWithoutWifi.asks(paired = true, active = false, reachable = true, busy = false))
        assertFalse("nothing could be set up", DriveWithoutWifi.asks(paired = true, active = true, reachable = false, busy = false))
        assertFalse(DriveWithoutWifi.asks(paired = true, active = true, reachable = true, busy = true))
    }

    @Test fun aWayThatThePhoneRefusedIsNotPromised() {
        assertTrue(DriveWithoutWifi.TITLE in DriveWithoutWifi.screenLost(refused = false))
        assertFalse(DriveWithoutWifi.TITLE in DriveWithoutWifi.screenLost(refused = true))
        assertTrue("Activate" in DriveWithoutWifi.screenLost(refused = true))
        assertFalse(DriveWithoutWifi.row(refused = true) == DriveWithoutWifi.row(refused = false))
    }
}

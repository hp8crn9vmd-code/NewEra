package com.headswap.desk.dex

import com.headswap.desk.dex.DesktopConnectionButtonPolicy.State
import com.headswap.desk.dex.DesktopStatusBadgePolicy.Badge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopStatusBadgePolicyTest {
    private fun badge(state: State, failed: Boolean = false, stopped: Boolean = false, access: Boolean = true) =
        DesktopStatusBadgePolicy.badge(state, failed, stopped, access)

    @Test fun connectedWinsOverStaleFailure() = assertEquals(Badge.CONNECTED, badge(State.CONNECTED, failed = true))
    @Test fun failureWhileRunningNeedsAttention() = assertEquals(Badge.NEEDS_ATTENTION, badge(State.CONNECTING, failed = true))
    @Test fun stoppedFailureIsNotAnError() = assertEquals(Badge.NOT_CONNECTED, badge(State.IDLE, failed = true, stopped = true))
    @Test fun connectingShowsProgress() = assertEquals(Badge.CONNECTING, badge(State.CONNECTING))
    @Test fun idleWithoutAccessAsksForActivation() = assertEquals(Badge.ACTIVATION_NEEDED, badge(State.IDLE, access = false))
    @Test fun idleWithAccessIsNotConnected() = assertEquals(Badge.NOT_CONNECTED, badge(State.IDLE))
    @Test fun logOfferedOnlyForFailures() {
        assertTrue(DesktopStatusBadgePolicy.offersLog(Badge.NEEDS_ATTENTION))
        Badge.entries.filter { it != Badge.NEEDS_ATTENTION }.forEach { assertFalse(DesktopStatusBadgePolicy.offersLog(it)) }
    }
}

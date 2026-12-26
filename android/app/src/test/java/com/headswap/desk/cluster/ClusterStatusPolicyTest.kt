package com.headswap.desk.cluster

import com.headswap.desk.aa.AaMeta
import com.headswap.desk.cluster.ClusterStatusPolicy.State
import org.junit.Assert.assertEquals
import org.junit.Test

class ClusterStatusPolicyTest {
    private val turn = ClusterNavigationHint(AaMeta.T_RIGHT, "", 200)
    private fun route(mode: GuidanceInterest.Mode, hint: ClusterNavigationHint? = null, sample: Boolean = false) =
        ClusterRouteState(mode, hint, RouteNotificationCard.WAZE, sample)
    private fun of(enabled: Boolean = true, access: Boolean = true, connected: Boolean = true, carLink: Boolean = false,
        route: ClusterRouteState? = route(GuidanceInterest.Mode.ACTIVE), app: String? = "Waze") =
        ClusterStatusPolicy.of(enabled, access, connected, carLink, route, app)

    @Test fun namesWhatIsMissingFirst() {
        assertEquals(State.OFF, of(enabled = false, access = false).state)
        assertEquals(State.NO_ACCESS, of(access = false, connected = false).state)
        assertEquals(State.NO_CAR, of(connected = false, route = null).state)
        assertEquals(State.OTHER_LINK, of(carLink = true, route = null).state)
        assertEquals(State.NOT_ASKED, of(route = route(GuidanceInterest.Mode.NONE)).state)
        assertEquals(State.WAITING, of(route = route(GuidanceInterest.Mode.REQUESTED)).state)
    }

    @Test fun saysTheTurnInWords() {
        assertEquals("Turn right in 200 m", of(route = route(GuidanceInterest.Mode.ACTIVE, turn)).title)
        assertEquals("Turn right in 1.2 km", of(route = route(GuidanceInterest.Mode.ACTIVE, turn.copy(distanceMeters = 1249))).title)
        assertEquals("From Waze, on the instrument cluster now.", of(route = route(GuidanceInterest.Mode.ACTIVE, turn)).detail)
        assertEquals(State.SHOWING, of(access = false, route = route(GuidanceInterest.Mode.ACTIVE, turn, sample = true)).state)
    }
}

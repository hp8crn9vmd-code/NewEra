package com.headswap.desk.cluster

import com.headswap.desk.aa.AaMeta
import java.util.Locale

/** What the route source of the current connection does right now. [app]: the package the turn came from. */
internal data class ClusterRouteState(val mode: GuidanceInterest.Mode, val hint: ClusterNavigationHint?, val app: String?, val sample: Boolean)

/** The state of the navigation prompts in words, for the page of the instrument cluster. */
internal object ClusterStatusPolicy {
    enum class State { OFF, NO_ACCESS, NO_CAR, OTHER_LINK, NOT_ASKED, WAITING, SHOWING }
    data class View(val state: State, val title: String, val detail: String)

    fun of(enabled: Boolean, access: Boolean, connected: Boolean, carLink: Boolean, route: ClusterRouteState?, appName: String?): View = when {
        !enabled -> View(State.OFF, "Off", "The car gets no directions.")
        route?.sample == true -> View(State.SHOWING, title(route.hint), "This is the sample. Look at the instrument cluster.")
        !access -> View(State.NO_ACCESS, "Notification access needed", "NewEra reads the next turn from the notification of your navigation app.")
        connected && carLink -> View(State.OTHER_LINK, "Not with this car", "It is connected over CarLink. NewEra can show turns only over CarLife.")
        !connected || route == null -> View(State.NO_CAR, "Ready", "Connect to the car to see here what it shows.")
        route.mode == GuidanceInterest.Mode.NONE -> View(State.NOT_ASKED, "The car hasn't asked for directions",
            "Not every car shows them. Open the navigation view of the instrument cluster or the HUD.")
        route.hint == null -> View(State.WAITING, "Waiting for a route", "Start navigation in Google Maps, Waze or another navigation app.")
        else -> View(State.SHOWING, title(route.hint), if (appName == null) "On the instrument cluster now." else "From $appName, on the instrument cluster now.")
    }

    private fun title(hint: ClusterNavigationHint?): String {
        val turn = hint?.let { NAMES[it.nextTurn] } ?: "Next turn"
        return hint?.distanceMeters?.let { "$turn in ${distance(it)}" } ?: turn
    }

    fun distance(meters: Int): String = if (meters < 1000) "$meters m" else "%.1f km".format(Locale.ROOT, meters / 1000.0)

    private val NAMES = mapOf(AaMeta.T_FRONT to "Straight on", AaMeta.T_RIGHT_FRONT to "Slight right", AaMeta.T_RIGHT to "Turn right",
        AaMeta.T_RIGHT_BACK to "Sharp right", AaMeta.T_BACK to "U-turn", AaMeta.T_LEFT_BACK to "Sharp left", AaMeta.T_LEFT to "Turn left",
        AaMeta.T_LEFT_FRONT to "Slight left", AaMeta.T_RING to "Roundabout", AaMeta.T_RING_OUT to "Leave the roundabout",
        AaMeta.T_LEFT_SIDE to "Exit left", AaMeta.T_RIGHT_SIDE to "Exit right", AaMeta.T_BRANCH_LEFT to "Keep left",
        AaMeta.T_BRANCH_RIGHT to "Keep right", AaMeta.T_DEST to "Destination", AaMeta.T_IN_FERRY to "Ferry")
}

package com.headswap.desk.dex

import android.app.Activity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import com.headswap.desk.CarLifeState
import com.headswap.desk.R
import com.headswap.desk.aa.AaPrefs
import com.headswap.desk.cluster.ClusterNavigationListener
import com.headswap.desk.cluster.ClusterStatusPolicy
import com.headswap.desk.cluster.ClusterStatusPolicy.State
import com.newera.launcher.apps.EnglishLabels

/** The instrument cluster: what the car shows right now, a sample to try it, and what may be shown. */
internal class ClusterPage(private val activity: Activity, private val ui: DesktopSetupViews, page: LinearLayout,
    private val prefs: AaPrefs, private val hasAccess: () -> Boolean, notificationSettings: () -> Unit, private val changed: () -> Unit) {
    private val status: DesktopSetupViews.Status
    private val button: Button
    private val prompts: DesktopSetupViews.Toggle
    private val streets: DesktopSetupViews.Toggle
    private val names = HashMap<String, String>()
    private var state = State.OFF

    init {
        val live = ui.section(page)
        status = ui.status(live)
        button = with(ui) { button(live, "") { act() }.underStatus() }
        val card = ui.card(page, footer = "Turns come from the notification of your navigation app: Google Maps, Waze, Yandex Navigator and others that show one. " +
            "Keep the notifications of that app turned on. Only cars whose instrument cluster or HUD asks for directions can show them.").rows
        prompts = ui.toggle(card, "Navigation prompts", prefs.metaNavi, "The next turn and its distance") { prefs.metaNavi = it; changed() }
        streets = ui.toggle(card, "Street names", prefs.metaNaviStreetNames, "The street of the next turn. Experimental") { prefs.metaNaviStreetNames = it }
        ui.navigation(card, "Notifications of your apps", "Opens Android's settings") { notificationSettings() }
    }

    private fun act() {
        when (state) {
            State.NO_ACCESS -> RestrictedSettings.request(activity, RestrictedSettings.Access.NOTIFICATIONS)
            State.WAITING -> ClusterNavigationListener.source?.showSample()
            else -> Unit
        }
        changed()
    }

    fun refreshChoices() {
        prompts.control.isChecked = prefs.metaNavi
        streets.control.isChecked = prefs.metaNaviStreetNames
    }

    /** Returns the short form for the list of settings. */
    fun render(): String {
        val route = ClusterNavigationListener.source?.state
        val view = ClusterStatusPolicy.of(prefs.metaNavi, hasAccess(), CarLifeState.running, CarLifeState.carLink, route, route?.app?.let(::name))
        state = view.state
        status.show(if (state == State.NO_ACCESS) R.drawable.ic_alert else R.drawable.ic_gauge, when (state) {
            State.SHOWING -> DesktopSetupViews.Tone.SUCCESS
            State.NO_ACCESS -> DesktopSetupViews.Tone.WARNING
            State.WAITING -> DesktopSetupViews.Tone.PROGRESS
            else -> DesktopSetupViews.Tone.NEUTRAL
        }, view.title, view.detail)
        val label = when (state) {
            State.NO_ACCESS -> "Allow notification access"
            State.WAITING -> "Show a sample turn"
            else -> ""
        }
        if (label.isNotEmpty() && button.text.toString() != label) button.text = label
        val visibility = if (label.isEmpty()) View.GONE else View.VISIBLE
        if (button.visibility != visibility) button.visibility = visibility
        streets.setEnabled(prefs.metaNavi)
        return view.title
    }

    private fun name(pkg: String): String? = names.getOrPut(pkg) {
        runCatching { EnglishLabels(activity).of(activity.packageManager.getApplicationInfo(pkg, 0)) }.getOrDefault("")
    }.takeIf { it.isNotEmpty() }
}

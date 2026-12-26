package com.headswap.desk.dex

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import com.headswap.desk.AppLog
import com.newera.launcher.ui.Sheet

/** The two things an activation needs from Android's own pages before it can begin. */
internal object ActivationHelp {
    private fun open(activity: Activity, vararg actions: String) {
        for (action in actions) if (runCatching { activity.startActivity(Intent(action)) }.isSuccess) return
    }

    fun developerOptions(activity: Activity, confirmed: () -> Unit) {
        Sheet.Builder(activity).setTitle("Turn on Developer options")
            .setMessage("Android hides them until you ask for them.\n\n1. Open About phone.\n2. Tap “Build number” 7 times. " +
                "Some phones keep it under “Software information”, or call it “OS version”.\n3. Enter the screen lock and come back.")
            .setNegativeButton("Later", null)
            .setNeutralButton("Already on") { _, _ -> DexPrefs(activity).developerOptionsConfirmed = true; confirmed() }
            .setPositiveButton("Open About phone") { _, _ ->
                open(activity, Settings.ACTION_DEVICE_INFO_SETTINGS, Settings.ACTION_SETTINGS)
            }.show()
    }

    fun wifi(activity: Activity) = open(activity, Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_SETTINGS)
}

/** "Allow everything": the list first, then one tap. What Android refuses is named, with the way to do it by hand. */
internal class GrantSheet(private val activity: Activity, private val ui: DesktopSetupViews, private val changed: () -> Unit) {
    fun ask(grants: List<PhoneGrantPolicy.Grant>) {
        if (grants.isEmpty() || PhoneGrants.running) return
        val list = ui.column().apply { setPadding(ui.dp(24), 0, ui.dp(24), 0) }
        grants.forEach { grant ->
            ui.text(list, grant.title, 16f, true).setPadding(0, ui.dp(10), 0, 0)
            ui.text(list, grant.reason, 14f).setPadding(0, ui.dp(1), 0, 0)
        }
        Sheet.Builder(activity).setTitle(if (grants.size == 1) "Allow this?" else "Allow everything?")
            .setView(list)
            .setNegativeButton("Not now", null)
            .setPositiveButton(if (grants.size == 1) "Allow" else "Allow all") { _, _ -> allow(grants) }.show()
    }

    private fun allow(grants: List<PhoneGrantPolicy.Grant>) {
        val app = activity.applicationContext
        val wait = Sheet.Builder(activity).setTitle("Allowing…").setMessage("Keep Wi-Fi on. This takes a few seconds.")
            .setCancelable(false).show()
        Thread({
            val result = runCatching { PhoneGrants.allow(app, grants) }
            result.exceptionOrNull()?.let { AppLog.e("PHONE allow everything", it) }
            activity.runOnUiThread {
                if (activity.isDestroyed) return@runOnUiThread
                wait.dismiss()
                changed()
                result.fold({ refused -> if (refused.isEmpty()) Toast.makeText(activity,
                    if (grants.size == 1) "${grants.single().title} is on" else "Everything is allowed", Toast.LENGTH_SHORT).show()
                    else refused(refused) }, { unreachable() })
            }
        }, "newera-grants").start()
    }

    private fun refused(grants: List<PhoneGrantPolicy.Grant>) {
        Sheet.Builder(activity).setTitle("Android kept some of them off")
            .setMessage(grants.joinToString("\n") { "• ${it.title}" } + "\n\nXiaomi, Oppo, Realme and OnePlus phones need one more switch for this: " +
                "“USB debugging (Security settings)” or “Disable permission monitoring” in Developer options. Then try again, or allow them one by one.")
            .setNegativeButton("Close", null)
            .setPositiveButton("Developer options") { _, _ ->
                runCatching { activity.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
            }.show()
    }

    private fun unreachable() {
        val wifi = WirelessDebugging.onWifi(activity)
        Sheet.Builder(activity).setTitle("Android did not answer")
            .setMessage(if (wifi) "Turn on Wireless debugging, then try again." else "Connect the phone to Wi-Fi and turn on Wireless debugging, then try again.")
            .setNegativeButton("Close", null)
            .setPositiveButton(if (wifi) "Open Wireless debugging" else "Open Wi-Fi") { _, _ ->
                if (wifi) runCatching { activity.startActivity(PhonePairingService.wirelessDebuggingIntent()) } else ActivationHelp.wifi(activity)
            }.show()
    }
}

/** The way to an activation as it stands now. A finished step says so; the next one says what to do. */
internal class ActivationSteps(ui: DesktopSetupViews, parent: LinearLayout) {
    private val rows = ActivationStepsPolicy.Step.entries.associateWith { ui.step(parent, it.ordinal + 1, it.title) }

    fun show(facts: ActivationStepsPolicy.Facts) = ActivationStepsPolicy.states(facts).forEach { (step, state) ->
        rows.getValue(step).update(state, ActivationStepsPolicy.detail(step, state, facts))
    }
}

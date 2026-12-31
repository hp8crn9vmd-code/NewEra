package com.headswap.desk.dex

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import com.headswap.desk.AppLog
import com.newera.launcher.ui.Sheet

/** Opens one of Android's pages for a step and comes back as soon as the step is done there. */
internal class SettingsTrip(private val activity: Activity, private val facts: () -> ActivationStepsPolicy.Facts,
    private val goOn: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var step: ActivationStepsPolicy.Step? = null
    private var until = 0L
    private var doneAt = 0L
    private val look = object : Runnable {
        override fun run() {
            val waiting = step ?: return
            val now = SystemClock.elapsedRealtime()
            if (!ActivationStepsPolicy.done(waiting, facts())) doneAt = 0 else if (doneAt == 0L) doneAt = now
            if (doneAt != 0L && (now - doneAt >= PAGE_LATE_MS || nextPageOpens(waiting))) comeBack()
            else if (now < until) main.postDelayed(this, LOOK_MS)
        }
    }

    /** Up to Android 14 the page answers "enable developer options first" until the settings have shown themselves once more. */
    private fun nextPageOpens(step: ActivationStepsPolicy.Step): Boolean = step != ActivationStepsPolicy.Step.DEVELOPER_OPTIONS ||
        activity.packageManager.resolveActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), 0)
            ?.activityInfo?.name?.contains("Disabled") != true

    fun start(step: ActivationStepsPolicy.Step, vararg pages: Intent) {
        cancel()
        // The page belongs to this task, so that it can be closed from here.
        if (pages.none { page -> runCatching { @Suppress("DEPRECATION") activity.startActivityForResult(page, REQUEST) }.isSuccess }) return
        this.step = step
        AutomaticPairing.tapsBuildNumber = step == ActivationStepsPolicy.Step.DEVELOPER_OPTIONS && AutomaticPairing.ready(activity)
        doneAt = 0
        until = SystemClock.elapsedRealtime() + LOOK_FOR_MS
        main.postDelayed(look, LOOK_MS)
    }

    private fun comeBack() {
        AppLog.i("PHONE activation: $step is done, back to NewEra", false)
        activity.finishActivity(REQUEST)
        // A page that was opened from there would stay on top.
        runCatching {
            activity.startActivity(Intent(activity, activity.javaClass).putExtra(EXTRA_CAME_BACK, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }.onFailure { AppLog.i("PHONE activation: Android kept its page open", false) }
    }

    /** By itself or by hand, the way goes on where it stopped. */
    fun resumed() {
        val finished = step ?: return
        cancel()
        if (ActivationStepsPolicy.done(finished, facts())) goOn()
    }

    fun cancel() { step = null; AutomaticPairing.tapsBuildNumber = false; main.removeCallbacks(look) }

    companion object {
        const val EXTRA_CAME_BACK = "com.headswap.desk.CAME_BACK"
        private const val REQUEST = 1407
        private const val LOOK_MS = 400L
        private const val LOOK_FOR_MS = 10 * 60_000L
        private const val PAGE_LATE_MS = 3_000L
    }
}

/** What an activation needs from Android's own pages before it can begin. */
internal object ActivationHelp {
    /** Android scrolls to the row and marks it, where its settings know the name. */
    fun page(action: String, row: String): Intent = Intent(action).putExtra(ROW, row)
        .putExtra(":settings:show_fragment_args", Bundle().apply { putString(ROW, row) })
    private const val ROW = ":settings:fragment_args_key"

    val aboutPhone get() = arrayOf(page(Settings.ACTION_DEVICE_INFO_SETTINGS, "build_number"), Intent(Settings.ACTION_SETTINGS))
    val wifi get() = arrayOf(Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_SETTINGS))

    fun open(activity: Activity, vararg pages: Intent) {
        for (page in pages) if (runCatching { activity.startActivity(page) }.isSuccess) return
    }

    fun developerOptions(activity: Activity, openAbout: () -> Unit = { open(activity, *aboutPhone) }, confirmed: () -> Unit) {
        Sheet.Builder(activity).setTitle("Turn on Developer options")
            .setMessage(DeveloperOptionsPolicy.whereToTap(Build.MANUFACTURER) + " Then enter the screen lock.")
            .setNegativeButton("Later", null)
            .setNeutralButton("Already on") { _, _ -> DexPrefs(activity).developerOptionsConfirmed = true; confirmed() }
            .setPositiveButton("Open About phone") { _, _ -> openAbout() }.show()
    }
}

/** "Allow everything": the list first, then one tap. What Android refuses is named, with the way to do it by hand. */
internal class GrantSheet(private val activity: Activity, private val ui: DesktopSetupViews, private val changed: () -> Unit) {
    fun ask(grants: List<PhoneGrantPolicy.Grant>) {
        if (grants.isEmpty() || PhoneGrants.running) return
        Sheet.Builder(activity).setTitle(if (grants.size == 1) "Allow this?" else "Allow everything?")
            .setView(column().also { list(it, grants) })
            .setNegativeButton("Not now", null)
            .setPositiveButton(if (grants.size == 1) "Allow" else "Allow all") { _, _ -> allow(grants) }.show()
    }

    /** Before the first activation: one answer for reading the code and for everything that is allowed afterwards. */
    fun askForAutomatic(missing: List<PhoneGrantPolicy.Grant>, answer: (Boolean) -> Unit) {
        val content = column()
        ui.text(content, "You connect to Wi-Fi and answer Android's questions. NewEra turns on Wireless debugging, reads the pairing code, " +
            "enters it and activates itself.", 15f)
        ui.text(content, "For this, Android asks you to turn on “NewEra automatic pairing” under Accessibility. It reads only Android's settings, " +
            "only during an activation, and is turned off again after the pairing. Android's warning about full control is the same for every such service. If a new code is ever needed, NewEra turns it on again for that moment.", 14f)
            .setPadding(0, ui.dp(8), 0, 0)
        if (missing.isNotEmpty()) {
            ui.text(content, "Once activated, NewEra allows itself:", 15f, true).setPadding(0, ui.dp(16), 0, 0)
            list(content, missing)
        }
        Sheet.Builder(activity).setTitle("Activate automatically?")
            .setView(content)
            .setNegativeButton("Type the code myself") { _, _ -> answer(false) }
            .setPositiveButton("Allow") { _, _ -> answer(true) }.show()
    }

    private fun column() = ui.column().apply { setPadding(ui.dp(24), 0, ui.dp(24), 0) }

    private fun list(parent: LinearLayout, grants: List<PhoneGrantPolicy.Grant>) = grants.forEach { grant ->
        ui.text(parent, grant.title, 16f, true).setPadding(0, ui.dp(10), 0, 0)
        ui.text(parent, grant.reason, 14f).setPadding(0, ui.dp(1), 0, 0)
    }

    /** Without another question: these are [grants] that the person has agreed to. */
    fun allow(grants: List<PhoneGrantPolicy.Grant>) {
        if (grants.isEmpty() || PhoneGrants.running) return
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
                if (wifi) runCatching { activity.startActivity(PhonePairingService.wirelessDebuggingIntent()) } else ActivationHelp.open(activity, *ActivationHelp.wifi)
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

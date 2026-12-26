package com.headswap.desk.dex

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ScrollView
import com.headswap.desk.component.DesktopComponents
import com.headswap.desk.CarLifeState
import com.newera.launcher.ui.Sheet

/** Resumable first-run setup. Android permissions are granted only through explicit system UI. */
class DesktopOnboardingActivity : Activity() {
    private val ui by lazy { DesktopSetupViews(this) }
    private val prefs by lazy { DexPrefs(this) }
    private var step = 0
    private var ready = false
    private var positions = IntArray(2)
    private var displayedStep = -1
    private var viewport: ScrollView? = null
    private fun rememberScroll() {
        if (displayedStep in positions.indices) viewport?.let { positions[displayedStep] = it.scrollY }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        positions = savedInstanceState?.getIntArray("positions")?.takeIf { it.size == 2 } ?: positions
        step = (savedInstanceState?.getInt("step")
            ?: if (prefs.initialSetupInProgress) prefs.initialSetupStep else 0).coerceIn(0, 2)
        prefs.initialSetupAutoPending = false
        prefs.initialSetupInProgress = true
        saveProgress()
        ready = true
    }
    override fun onResume() { super.onResume(); RestrictedSettings.returned(this); if (ready) { if (step == 2) openActivationStep() else render() } }
    override fun onSaveInstanceState(outState: Bundle) { rememberScroll(); outState.putIntArray("positions", positions); outState.putInt("step", step); super.onSaveInstanceState(outState) }

    private fun render() {
        rememberScroll()
        val body = ui.page()
        val scroll = ui.phoneScroll(this, body)
        viewport = scroll; displayedStep = step
        setContentView(scroll)
        val y = positions.getOrNull(step) ?: 0
        if (y > 0) scroll.post { scroll.scrollTo(0, y) }
        ui.brandHeader(body, "Set up NewEra")
        ui.stepper(body, STEPS, step)
        when (step) {
            0 -> carScreens(body)
            1 -> permissions(body)
            else -> return
        }
        ui.button(body, "Continue", DesktopSetupViews.Emphasis.PRIMARY) { moveTo(step + 1) }.apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = ui.dp(24)
            isEnabled = step != 0 || profileAvailable()
        }
        val footer = ui.buttonRow(body)
        if (step > 0) ui.inRow(ui.button(footer, "Back", DesktopSetupViews.Emphasis.QUIET) { moveTo(step - 1) }, first = true)
        ui.inRow(ui.button(footer, "Later", DesktopSetupViews.Emphasis.QUIET) { closeSetup() }, first = step == 0)
    }

    private fun permissions(parent: LinearLayout) {
        intro(parent, "Allow what NewEra needs", "Android asks for each one separately.")
        DesktopPermissionList(this, ui).headswap(parent, includeOptional = false)
    }

    /** The choice itself is on the page: a picture, a name and one line for each car screen. */
    private fun carScreens(parent: LinearLayout) {
        intro(parent, "Choose your car screen", "You can change it at any time.")
        val rows = ui.card(parent).rows
        for (profile in DesktopProfilePicker.list(this, prefs.desktopMode, ::choiceUnlocked, ::applyProfile)) {
            ui.screenChoice(rows) { profile.choose() }.apply {
                show(profile.name, profile.detail, profile.art)
                chosen(profile.selected)
            }
        }
        if (!profileAvailable()) ui.text(parent, "This car screen isn't available on this phone. Choose another one.", 14f)
            .setTextColor(NewEraPalette.warning)
    }

    private fun intro(parent: LinearLayout, heading: String, detail: String) {
        ui.text(parent, heading, 20f, true).apply { isAccessibilityHeading = true; setPadding(ui.dp(4), ui.dp(20), 0, 0) }
        ui.text(parent, detail, 15f).setPadding(ui.dp(4), ui.dp(4), 0, 0)
    }

    private fun profileAvailable() = profileAvailable(this, prefs)

    private fun choiceUnlocked(): Boolean = !CarLifeState.running && !PhonePairingService.active && !DexState.running

    private fun applyProfile(mode: Int, entry: com.headswap.desk.component.DesktopComponentEntry?, media: Boolean) {
        if (DesktopBackendTransitionPolicy.requiresActivationEnd(DelegatedDesktopAccess.ownsActivation,
                prefs.accessMode, prefs.accessModeFor(mode))) {
            Sheet.Builder(this).setTitle("End the current activation first")
                .setMessage("This car screen is activated in another way. End the current activation, then choose it again.")
                .setPositiveButton("Open activation") { _, _ -> openActivation() }
                .setNegativeButton("Cancel", null).show()
            return
        }
        if (entry == null) DesktopComponents.clear(this)
        else if (!DesktopComponents.select(this, entry, media)) {
            Sheet.Builder(this).setTitle("The app has changed")
                .setMessage("Choose the car screen again to check the installed app.")
                .setPositiveButton("OK", null).show()
            return
        }
        prefs.desktopMode = mode
        render()
    }

    private fun openActivationStep() {
        if (isFinishing) return
        startActivity(Intent(this, DesktopWizardActivationActivity::class.java)
            .putExtra(DexSetupActivity.EXTRA_SHOW_ACTIVATION, true)
            .putExtra(DexSetupActivity.EXTRA_RETURN_TO_SETUP, true))
        finish()
    }

    private fun saveProgress() {
        prefs.initialSetupStep = step
        if (step == 2) prefs.initialSetupReviewed = true
    }
    private fun moveTo(next: Int) { step = next.coerceIn(0, 2); saveProgress(); if (step == 2) openActivationStep() else render() }
    private fun closeSetup() { prefs.initialSetupInProgress = false; finish() }
    private fun openActivation() {
        saveProgress()
        startActivity(Intent(this, DexSetupActivity::class.java)
            .putExtra(DexSetupActivity.EXTRA_SHOW_ACTIVATION, true)
            .putExtra(DexSetupActivity.EXTRA_RETURN_TO_SETUP, true))
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == DesktopPermissionList.REQUEST) DesktopPermissionList.answered(this, permissions)
        if (requestCode == DesktopPermissionList.REQUEST && step == 1) render()
    }
    @Suppress("OVERRIDE_DEPRECATION") override fun onBackPressed() { if (step > 0) moveTo(step - 1) else closeSetup() }

    companion object {
        /** The names of the setup steps, also shown on the last one, which is its own screen. */
        val STEPS = listOf("Car screen", "Permissions", "Activation")

        internal fun profileAvailable(context: Context, prefs: DexPrefs): Boolean = when (prefs.desktopMode) {
            DesktopModePolicy.SAMSUNG_DEX -> SamsungDexCapability.isAvailable(context)
            else -> true
        }
        fun batteryExempt(context: Context): Boolean = context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) == true
        fun requestBatteryExemption(activity: Activity) {
            if (batteryExempt(activity)) return
            val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${activity.packageName}"))
            for (intent in listOf(request, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}")))) {
                try { activity.startActivity(intent); return } catch (_: RuntimeException) { }
            }
            Sheet.Builder(activity).setTitle("Background operation")
                .setMessage("Open phone Settings → Apps → NewEra → Battery and allow unrestricted usage.")
                .setPositiveButton("Got it", null).show()
        }
    }
}

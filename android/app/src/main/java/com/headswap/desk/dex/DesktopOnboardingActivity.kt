package com.headswap.desk.dex

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ScrollView
import com.headswap.desk.AppLocale
import com.headswap.desk.component.DesktopComponents
import com.headswap.desk.CarLifeState

/** Resumable first-run setup. Android permissions are granted only through explicit system UI. */
class DesktopOnboardingActivity : Activity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLocale.wrap(base))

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
    override fun onResume() { super.onResume(); if (ready) { if (step == 2) openActivationStep() else render() } }
    override fun onSaveInstanceState(outState: Bundle) { rememberScroll(); outState.putIntArray("positions", positions); outState.putInt("step", step); super.onSaveInstanceState(outState) }

    private fun render() {
        rememberScroll()
        val body = ui.column().apply { setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(24)) }
        val scroll = ui.phoneScroll(this, body)
        viewport = scroll; displayedStep = step
        setContentView(scroll)
        val y = positions.getOrNull(step) ?: 0
        if (y > 0) scroll.post { scroll.scrollTo(0, y) }
        val header = LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            body.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        ui.brand(header, 44)
        val copy = ui.column()
        header.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        ui.text(copy, "Set up NewEra", 22f, true).apply { isAccessibilityHeading = true; setPadding(0, 0, 0, 0) }
        ui.stepper(body, listOf("Desktop", "Permissions", "Activation"), step)
        when (step) {
            0 -> components(body)
            1 -> permissions(body)
            else -> return
        }
        if (step < 2) ui.button(body, if (step == 0) "Continue to permissions" else "Continue to activation",
            DesktopSetupViews.Emphasis.PRIMARY) { moveTo(step + 1) }.apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = ui.dp(16)
            isEnabled = step != 0 || profileAvailable()
        }
        val footer = ui.buttonRow(body)
        if (step > 0) ui.inRow(ui.button(footer, "Back", DesktopSetupViews.Emphasis.QUIET) { moveTo(step - 1) }, first = true)
        ui.inRow(ui.button(footer, "Close setup", DesktopSetupViews.Emphasis.QUIET) { closeSetup() }, first = step == 0)
    }
    private fun permissions(parent: LinearLayout) {
        val list = DesktopPermissionList(this, ui)
        val permissions = ui.section(parent, "Permissions")
        ui.text(permissions, "Review the access needed for your selected activation method. Android asks for each grant separately.", 14f)
        list.headswap(permissions, includeOptional = false)
        if (PhonePairingService.notificationBlock(this, needsCode = true) != null) {
            ui.text(permissions, "Notifications are needed to complete setup and receive activation codes.", 14f)
                .setTextColor(NewEraPalette.warning)
        }
    }
    private fun components(parent: LinearLayout) {
        val card = ui.section(parent, "Desktop")
        val selected = DesktopComponents.selected(this).takeIf { prefs.desktopMode == DesktopModePolicy.ANDROID_DESKTOP }
        val name = selected?.let(DesktopProfilePicker::name) ?: when (prefs.desktopMode) {
            DesktopModePolicy.SAMSUNG_DEX -> "Samsung DeX"
            else -> "Android Desktop"
        }
        ui.choice(card, "Desktop: $name ▾") { chooseProfile() }
        ui.text(card, when (prefs.desktopMode) {
            DesktopModePolicy.SAMSUNG_DEX -> "The Samsung desktop is in use. It doesn't need a separate component; the access method will be chosen in the activation step."
            else -> if (selected != null) "A compatible installed panel is selected."
                else "Android Desktop is built in. Nothing else needs to be installed."
        })
        ui.text(card, if (profileAvailable()) "Desktop ready for setup"
            else "Choose the built-in Android Desktop to continue.", 14f, true).apply {
            setTextColor(if (profileAvailable()) NewEraPalette.success else NewEraPalette.warning)
        }
    }

    private fun profileAvailable() = profileAvailable(this, prefs)

    private fun choiceUnlocked(): Boolean = !CarLifeState.running && !PhonePairingService.active && !DexState.running

    private fun chooseProfile() {
        if (!choiceUnlocked()) return
        DesktopProfilePicker.show(this, prefs.desktopMode, ::choiceUnlocked) { mode, entry, media ->
            if (DesktopBackendTransitionPolicy.requiresActivationEnd(DelegatedDesktopAccess.ownsActivation,
                    prefs.accessMode, prefs.accessModeFor(mode))) {
                AlertDialog.Builder(this).setTitle("Changing the access method")
                    .setMessage("First end the current activation on the “Activation” screen, then choose this desktop.")
                    .setPositiveButton("Open activation") { _, _ -> openActivation() }
                    .setNegativeButton("Cancel", null).show()
                return@show
            }
            if (entry == null) DesktopComponents.clear(this)
            else if (!DesktopComponents.select(this, entry, media)) {
                AlertDialog.Builder(this).setTitle("Component changed")
                    .setMessage("Reopen the profile list and check the installed component.")
                    .setPositiveButton("Got it", null).show()
                return@show
            }
            prefs.desktopMode = mode
            render()
        }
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
        if (requestCode == DesktopPermissionList.REQUEST && step == 1) render()
    }
    @Suppress("DEPRECATION") override fun onBackPressed() { if (step > 0) moveTo(step - 1) else closeSetup() }

    companion object {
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
            AlertDialog.Builder(activity).setTitle("Background operation")
                .setMessage("Open phone Settings → Apps → NewEra → Battery and allow unrestricted usage.")
                .setPositiveButton("Got it", null).show()
        }
    }
}

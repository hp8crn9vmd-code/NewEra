package com.headswap.desk.dex

import android.content.Context
import com.headswap.desk.aa.DesktopResolution
import com.headswap.desk.aa.DesktopGeometryPolicy
import com.headswap.desk.aa.DesktopVideoSelection
import com.headswap.desk.aa.FpsSetting
import com.headswap.desk.aa.InterfaceSize
import com.headswap.desk.desktop.AppScale
import com.headswap.desk.voice.VoiceMicrophone

internal enum class PhoneIdleMode(val label: String) {
    PANEL("Turn off screen"), CURTAIN("Dim screen"), DISABLED("No timer")
}

/** Preferences are separate from upstream HeadSwap/Android Auto settings. */
class DexPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("headswap_dex", Context.MODE_PRIVATE)

    init {
        // Capture an empty installation before the first UI writes unrelated defaults. A simple
        // getInt(..., DRIVEDECK) would silently migrate old users who kept Android Desktop.
        synchronized(DexPrefs::class.java) {
            if (!prefs.contains("initial_setup_auto_pending")) {
                val previous = prefs.all
                val fresh = previous.isEmpty()
                prefs.edit().apply {
                    if (!previous.containsKey("desktop_mode"))
                        putInt("desktop_mode", DesktopOnboardingPolicy.initialProfile(null, !fresh))
                    putBoolean("initial_setup_auto_pending", fresh)
                }.apply()
            }
        }
    }
    internal var phoneScreenMode: PhoneIdleMode
        get() = PhonePanelPolicy.screenMode(prefs.getString("phone_screen_mode", null),
            prefs.getString("phone_idle_mode", null), PhonePanelPolicy.prefersCurtain)
        set(value) {
            require(value != PhoneIdleMode.DISABLED)
            prefs.edit().putString("phone_screen_mode", value.name).apply()
        }
    internal var phoneTimerEnabled: Boolean
        get() = prefs.getBoolean("phone_idle_timer_enabled", prefs.getString("phone_idle_mode", null) != PhoneIdleMode.DISABLED.name)
        set(value) { prefs.edit().putBoolean("phone_idle_timer_enabled", value).apply() }
    internal val phoneIdleMode: PhoneIdleMode get() = if (phoneTimerEnabled) phoneScreenMode else PhoneIdleMode.DISABLED
    internal var phoneIdleTimeout: PhoneIdleTimeout
        get() = PhoneIdleTimeout.restore(prefs.getString("phone_idle_timeout", null))
        set(value) { prefs.edit().putString("phone_idle_timeout", value.name).apply() }
    /** What the driver speaks: a language tag, or [com.headswap.desk.voice.VoiceLanguage.AUTOMATIC] for the languages of the phone. */
    var voiceLanguage: String
        get() = prefs.getString("voice_language", null).orEmpty()
        set(value) { prefs.edit().putString("voice_language", value).apply() }
    /** Which microphone listens to the driver: [VoiceMicrophone]. */
    var voiceMicrophone: VoiceMicrophone
        get() = VoiceMicrophone.entries.firstOrNull { it.name == prefs.getString("voice_microphone", null) } ?: VoiceMicrophone.AUTOMATIC
        set(value) { prefs.edit().putString("voice_microphone", value.name).apply() }
    /** A tap on a text field in the car starts to listen, in place of the keyboard. */
    var voiceOnTap: Boolean
        get() = prefs.getBoolean("voice_on_tap", true)
        set(value) { prefs.edit().putBoolean("voice_on_tap", value).apply() }
    /** What NewEra has learned, not a choice: the car's microphone heard the driver when the phone's did not. */
    var voiceHeardByCar: Boolean
        get() = prefs.getBoolean("voice_heard_by_car", false)
        set(value) { if (value != voiceHeardByCar) prefs.edit().putBoolean("voice_heard_by_car", value).apply() }
    /** Panel control is opt-in. An explicit choice is kept across updates. */
    var desktopPanelControl: Boolean
        get() = prefs.getBoolean("desktop_panel_control", false)
        set(value) { prefs.edit().putBoolean("desktop_panel_control", value).apply() }
    /** What the last connection showed of the car screen while the phone is locked. null: not seen yet. */
    internal var carLock: CarLock?
        get() = CarLock.entries.firstOrNull { it.name == learned("car_lock") }
        set(value) = learn("car_lock", value?.name)
    /** In how many connections the picture of the car went away with the phone and came back with it. */
    var carSleepProofs: Int
        get() = learned("car_sleep_proofs")?.toIntOrNull() ?: 0
        set(value) = learn("car_sleep_proofs", value.toString())
    /** Switching off the panel of this phone took the picture away from the car. */
    var panelDarkensCar: Boolean
        get() = learned("panel_darkens_car") == "true"
        set(value) = learn("panel_darkens_car", value.toString())

    /** Learned about this system. An update of Android may change it, so it holds for one build only. */
    private fun learned(key: String): String? = prefs.getString(key, null)?.takeIf { it.startsWith(android.os.Build.FINGERPRINT + "|") }?.substringAfterLast('|')
    private fun learn(key: String, value: String?) { prefs.edit().putString(key, value?.let { "${android.os.Build.FINGERPRINT}|$it" }).apply() }
    /** First activation offers USB playback. Changing the selection takes effect on the next activation. */
    var usbPlaybackAudio: Boolean
        get() = prefs.getBoolean("desktop_usb_playback_audio", true)
        set(value) { prefs.edit().putBoolean("desktop_usb_playback_audio", value).apply() }
    /** Explicit consent selection only. The next activation applies the network debugging mode. */
    var independentRecoveryWithoutWifi: Boolean
        get() = prefs.getBoolean("independent_recovery_without_wifi", false)
        set(value) { prefs.edit().putBoolean("independent_recovery_without_wifi", value).apply() }
    private fun backendKey(profile: Int) =
        if (profile == DesktopModePolicy.SAMSUNG_DEX) "dex_access_backend" else "desktop_access_backend"

    var accessMode: DesktopAccessMode
        get() = accessModeFor(desktopMode)
        set(value) {
            val profile = desktopMode
            require(value in DesktopAccessMode.optionsFor(profile)) { "This access method isn't available for the selected profile" }
            prefs.edit().putString(backendKey(profile), value.name).apply()
        }

    private fun activationMethodKey(profile: Int) =
        if (profile == DesktopModePolicy.SAMSUNG_DEX) "dex_activation_method" else "desktop_activation_method"

    var activationMethod: ActivationMethod
        get() = ActivationMethod.restore(desktopMode, prefs.getString(activationMethodKey(desktopMode), null), accessMode)
        set(value) {
            val profile = desktopMode
            val backend = requireNotNull(value.backend(profile)) { "This activation method isn't available for the selected profile" }
            require(backend in DesktopAccessMode.optionsFor(profile))
            prefs.edit().putString(activationMethodKey(profile), value.name)
                .putString(backendKey(profile), backend.name).apply()
        }

    /** Read a profile's existing backend before changing the profile or component selection. */
    fun accessModeFor(profile: Int): DesktopAccessMode {
        val saved = prefs.getString(backendKey(profile), null) ?: prefs.getString("access_backend", null)
        val legacy = if (prefs.contains("use_shizuku")) prefs.getBoolean("use_shizuku", true) else null
        return DesktopAccessMode.restore(profile, saved, legacy)
    }
    var useShizuku: Boolean
        get() = accessMode == DesktopAccessMode.SHIZUKU
        set(value) {
            accessMode = if (value) DesktopAccessMode.SHIZUKU
                else DesktopAccessMode.optionsFor(desktopMode).single { it != DesktopAccessMode.SHIZUKU }
        }
    var useDelegated: Boolean
        get() = accessMode == DesktopAccessMode.COMPUTER
        set(value) {
            if (value) accessMode = DesktopAccessMode.COMPUTER
            else if (useDelegated) accessMode = DesktopAccessMode.SHIZUKU
        }
    val useDesktopService: Boolean get() = accessMode != DesktopAccessMode.LEGACY_ADB
    /** Called on the setup worker before instrumentation deliberately restarts this package. */
    internal fun persistActivationSelection(audio: Boolean, screen: Boolean): Boolean {
        val profile = desktopMode
        if (profile == DesktopModePolicy.SAMSUNG_DEX || !useDelegated ||
            usbPlaybackAudio != audio || desktopPanelControl != screen) return false
        return prefs.edit().putString(backendKey(profile), DesktopAccessMode.COMPUTER.name)
            .putBoolean("desktop_usb_playback_audio", audio)
            .putBoolean("desktop_panel_control", screen).commit()
    }
    /** DriveDeck is no longer offered: an old DriveDeck choice reads as the built-in Android Desktop. */
    var desktopMode: Int
        get() = prefs.getInt("desktop_mode", DesktopModePolicy.ANDROID_DESKTOP).let {
            if (it == DesktopModePolicy.SAMSUNG_DEX) it else DesktopModePolicy.ANDROID_DESKTOP
        }
        set(value) {
            DesktopModePolicy.requireMode(value)
            require(value != DesktopModePolicy.DRIVEDECK) { "DriveDeck is not available" }
            prefs.edit().putInt("desktop_mode", value).apply()
        }
    /** Pre-unification values, in order of precedence when the new setting is absent. */
    var shizukuDensity: Int
        get() = prefs.getInt("shizuku_density", prefs.getInt("density", 128)).coerceIn(120, 320)
        set(value) { require(value in 120..320); prefs.edit().putInt("shizuku_density", value).apply() }
    var desktopResolution: DesktopResolution
        get() = DesktopResolution.restore(prefs.getString("desktop_resolution", null))
        set(value) { prefs.edit().putString("desktop_resolution", value.name).apply() }
    private fun customDesktopSize(): Pair<Int, Int> {
        val parts = prefs.getString("desktop_custom_size", null)?.split('x')
        val width = parts?.takeIf { it.size == 2 }?.get(0)?.toIntOrNull()
        val height = parts?.takeIf { it.size == 2 }?.get(1)?.toIntOrNull()
        return if (width != null && height != null && DesktopGeometryPolicy.accepts(width, height)) width to height
            else DesktopResolution.DEFAULT.width to DesktopResolution.DEFAULT.height
    }
    val customDesktopWidth: Int get() = customDesktopSize().first
    val customDesktopHeight: Int get() = customDesktopSize().second
    /** One preference value keeps width and height atomic; invalid input changes nothing. */
    fun setCustomDesktopSize(width: Int, height: Int) {
        DesktopGeometryPolicy.requireDimensions(width, height)
        prefs.edit().putString("desktop_custom_size", "${width}x$height")
            .putString("desktop_resolution", DesktopResolution.CUSTOM.name).apply()
    }
    /** What was chosen before, the own size included, as one change. */
    fun restoreResolution(resolution: DesktopResolution, customWidth: Int, customHeight: Int) {
        DesktopGeometryPolicy.requireDimensions(customWidth, customHeight)
        prefs.edit().putString("desktop_custom_size", "${customWidth}x$customHeight").putString("desktop_resolution", resolution.name).apply()
    }
    val desktopResolutionLabel: String get() = if (desktopResolution == DesktopResolution.CUSTOM)
        customDesktopSize().let { "${it.first} × ${it.second}" } else desktopResolution.title
    fun desktopVideoSelection(): DesktopVideoSelection = customDesktopSize().let {
        DesktopVideoSelection(desktopResolution, desktopDensity, it.first, it.second, interfaceSize)
    }
    /** Zero selects proportional DPI, also when nothing was ever chosen; an older explicit DPI is retained on upgrade. */
    var desktopDensity: Int
        get() = prefs.getInt("desktop_density",
            if (prefs.contains("shizuku_density") || prefs.contains("density")) shizukuDensity else 0).let {
            if (it == 0) 0 else it.coerceIn(DesktopGeometryPolicy.MIN_DENSITY, DesktopGeometryPolicy.MAX_DENSITY)
        }
        set(value) { if (value != 0) DesktopGeometryPolicy.requireDensity(value); prefs.edit().putInt("desktop_density", value).apply() }
    /** Relative to the automatic size. Choosing one ends an explicit DPI. */
    var interfaceSize: InterfaceSize
        get() = InterfaceSize.of(prefs.getInt("desktop_scale", InterfaceSize.AUTOMATIC.percent))
        set(value) { prefs.edit().putInt("desktop_scale", value.percent).putInt("desktop_density", 0).apply() }
    val interfaceSizeLabel: String get() = if (desktopDensity == 0) interfaceSize.title else "$desktopDensity DPI"
    /** Desktop frame rate is stored independently of the Android Auto preference. */
    var desktopFps: FpsSetting
        get() = prefs.getString("desktop_fps", null).let { name -> FpsSetting.entries.firstOrNull { it.name == name } ?: FpsSetting.FPS15 }
        set(value) { prefs.edit().putString("desktop_fps", value.name).apply() }
    /** A transport budget, not a forced frame rate. Existing FPS values remain readable for migration. */
    var desktopBitrateMbps: Int
        get() = prefs.getInt("desktop_bitrate_mbps", 8).coerceIn(1, 20)
        set(value) { require(value in 1..20); prefs.edit().putInt("desktop_bitrate_mbps", value).apply() }
    /** Off by default: CarLife starts only when the user taps Connect, not when USB is attached. */
    var autoConnectUsb: Boolean
        get() = prefs.getBoolean("auto_connect_usb", false)
        set(value) { prefs.edit().putBoolean("auto_connect_usb", value).apply() }
    var autoMusicPlayback: Boolean
        get() = prefs.getBoolean("auto_music_playback", true)
        set(value) { prefs.edit().putBoolean("auto_music_playback", value).apply() }
    /** NewEra connects the Bluetooth of the car by itself while the car screen is used, see CarReach. */
    var carBluetooth: Boolean
        get() = prefs.getBoolean("car_bluetooth", true)
        set(value) { prefs.edit().putBoolean("car_bluetooth", value).apply() }
    var barSize: com.headswap.desk.desktop.BarSize
        get() = com.headswap.desk.desktop.BarSize.of(prefs.getInt("bar_size", 100))
        set(value) { prefs.edit().putInt("bar_size", value.percent).apply() }
    /** The dots of Android Desktop move. Otherwise they stand still. */
    var movingDesktop: Boolean
        get() = prefs.getBoolean("moving_desktop", true)
        set(value) { prefs.edit().putBoolean("moving_desktop", value).apply() }
    /** The notifications of the phone on the car screen. */
    var huNotificationsEnabled: Boolean
        get() = prefs.getBoolean("car_notices", true)
        set(value) { prefs.edit().putBoolean("car_notices", value).apply() }
    /** Who writes and what. Otherwise only which app has something new. */
    var noticeText: Boolean
        get() = prefs.getBoolean("car_notice_text", true)
        set(value) { prefs.edit().putBoolean("car_notice_text", value).apply() }
    /** Calls of the phone and of messengers, with their buttons. */
    var carCalls: Boolean
        get() = prefs.getBoolean("car_calls", true)
        set(value) { prefs.edit().putBoolean("car_calls", value).apply() }
    var initialSetupAutoPending: Boolean
        get() = prefs.getBoolean("initial_setup_auto_pending", false)
        set(value) { prefs.edit().putBoolean("initial_setup_auto_pending", value).apply() }
    var initialSetupReviewed: Boolean
        get() = prefs.getBoolean("initial_setup_reviewed", initialSetupCompleted)
        set(value) { prefs.edit().putBoolean("initial_setup_reviewed", value).apply() }
    var initialSetupInProgress: Boolean
        get() = prefs.getBoolean("initial_setup_in_progress", false)
        set(value) { prefs.edit().putBoolean("initial_setup_in_progress", value).apply() }
    /** Up to 0.0.50 there was a page with permissions between the two. Both later pages lead to the activation. */
    var initialSetupStep: Int
        get() = prefs.getInt("initial_setup_step", 0).coerceIn(0, 1)
        set(value) { prefs.edit().putInt("initial_setup_step", value.coerceIn(0, 1)).apply() }

    /** Some phones do not report Developer options; then the user says so. */
    var developerOptionsConfirmed: Boolean
        get() = prefs.getBoolean("developer_options_confirmed", false)
        set(value) { prefs.edit().putBoolean("developer_options_confirmed", value).apply() }
    /** The phone was just paired: everything else is offered once, with one tap. */
    var offerGrants: Boolean
        get() = prefs.getBoolean("offer_grants", false)
        set(value) { prefs.edit().putBoolean("offer_grants", value).apply() }
    var grantsNoticeHidden: Boolean
        get() = prefs.getBoolean("grants_notice_hidden", false)
        set(value) { prefs.edit().putBoolean("grants_notice_hidden", value).apply() }

    /** The person agreed that NewEra reads the pairing code from Android's page. Asked before the first activation. */
    var readerAgreed: Boolean
        get() = prefs.getString("pairing_choice", null) == "READ"
        set(value) { prefs.edit().putString("pairing_choice", if (value) "READ" else null).apply() }
    /** Permissions the person agreed to together with the automatic pairing. They are given once NewEra is active. */
    var agreedGrants: Set<String>
        get() = prefs.getStringSet("agreed_grants", null).orEmpty().toSet()
        set(value) { prefs.edit().putStringSet("agreed_grants", value).apply() }
    /** Android refused the saved pairing while nobody was there. NewEra gets a new code when it is opened. */
    var newCodeNeeded: Boolean
        get() = prefs.getBoolean("new_code_needed", false)
        set(value) { prefs.edit().putBoolean("new_code_needed", value).apply() }
    /** Like [autoReactivationKey], for the request to connect to Wi-Fi. */
    var wifiAskedKey: String?
        get() = prefs.getString("wifi_asked_key", null)
        set(value) { prefs.edit().putString("wifi_asked_key", value).apply() }

    /** Android 17: the question whether NewEra may reach debugging without Wi-Fi comes once. Afterwards it is a row under Activation. */
    var withoutWifiAsked: Boolean
        get() = prefs.getBoolean("without_wifi_asked", false)
        set(value) { prefs.edit().putBoolean("without_wifi_asked", value).apply() }
    /** The person allowed it, and this phone did not. */
    var withoutWifiRefused: Boolean
        get() = prefs.getBoolean("without_wifi_refused", false)
        set(value) { prefs.edit().putBoolean("without_wifi_refused", value).apply() }
    /** The person has not heard of it yet. */
    var withoutWifiRefusalUntold: Boolean
        get() = prefs.getBoolean("without_wifi_refusal_untold", false)
        set(value) { prefs.edit().putBoolean("without_wifi_refusal_untold", value).apply() }

    /** The restart or update of the last automatic reactivation, see [AutoReactivationPolicy]. */
    var autoReactivationKey: String?
        get() = prefs.getString("auto_reactivation_key", null)
        set(value) { prefs.edit().putString("auto_reactivation_key", value).apply() }
    /** The same restart or update, and how often it has failed since. */
    var reactivationFailures: String?
        get() = prefs.getString("reactivation_failures", null)
        set(value) { prefs.edit().putString("reactivation_failures", value).apply() }
    var initialSetupCompleted: Boolean
        get() = prefs.getBoolean("initial_setup_completed", false)
        set(value) { prefs.edit().putBoolean("initial_setup_completed", value).apply() }

    /** Only what the user added: no app is listed in advance. Up to 0.0.46 there was one list and one switch for it. */
    var appScales: Map<String, AppScale>
        get() = prefs.getStringSet("app_scales", null)?.let(AppScale::restore)
            ?: if (prefs.getBoolean("compact_map_symbols", true))
                prefs.getStringSet("dpi_correction_packages", null).orEmpty().associateWith { AppScale.FINER } else emptyMap()
        set(value) { prefs.edit().putStringSet("app_scales", AppScale.store(value)).apply() }

    /** Removes the choices of [DefaultSettings], those of older versions included: they would come back as the choice of today. */
    internal fun restoreDefaults() {
        prefs.edit().apply { CHOICES.forEach(::remove) }.apply()
    }

    /** UI hint only; a successful live probe is still required before starting projection. */
    var hasPaired: Boolean
        get() = prefs.getBoolean("has_paired", pairingPort > 0 || connectPort > 0)
        set(value) { prefs.edit().putBoolean("has_paired", value).apply() }
    var host: String
        get() = prefs.getString("host", "127.0.0.1") ?: "127.0.0.1"
        set(value) { prefs.edit().putString("host", value.trim()).apply() }
    var enabled: Boolean
        get() = prefs.getBoolean("enabled", true)
        set(value) { prefs.edit().putBoolean("enabled", value).apply() }
    var pairingPort: Int
        get() = prefs.getInt("pairing_port", 0)
        set(value) { require(value == 0 || value in 1..65535); prefs.edit().putInt("pairing_port", value).apply() }
    var connectPort: Int
        get() = prefs.getInt("connect_port", 0)
        set(value) { require(value == 0 || value in 1..65535); prefs.edit().putInt("connect_port", value).apply() }

    internal companion object {
        val CHOICES = listOf(
            "desktop_resolution", "desktop_custom_size", "desktop_scale", "desktop_density", "shizuku_density", "density",
            "desktop_bitrate_mbps", "desktop_fps", "app_scales", "dpi_correction_packages", "compact_map_symbols",
            "desktop_panel_control", "phone_screen_mode", "phone_idle_mode", "phone_idle_timer_enabled", "phone_idle_timeout",
            "desktop_usb_playback_audio", "auto_music_playback", "voice_language", "voice_microphone", "voice_on_tap",
            "car_notices", "car_notice_text", "car_calls", "bar_size", "car_bluetooth", "moving_desktop")
    }
}

object DexState {
    @Volatile var status: String = "DeX not running"
    @Volatile var error: String? = null
    @Volatile var running: Boolean = false
    @Volatile var displayId: Int = -1
    /** Measured on the actual current display, never inferred solely from a permission grant. */
    @Volatile var independentPhoneLock: Boolean? = null
    /** Last acknowledged override for this session; never persisted or enabled automatically. */
    @Volatile var phoneScreenOff: Boolean = false
    @Volatile var phoneScreenBusy: Boolean = false
    @Volatile var phoneScreenError: String? = null
}

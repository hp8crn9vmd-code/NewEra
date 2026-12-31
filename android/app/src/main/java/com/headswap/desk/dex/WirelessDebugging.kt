package com.headswap.desk.dex

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.provider.Settings
import com.headswap.desk.AppLog

/**
 * Android's switch for Wireless debugging. NewEra turns it on only if the user allowed that ("Stay activated"), and
 * never turns it off: Android does so itself when the phone leaves the Wi-Fi network or restarts.
 */
internal object WirelessDebugging {
    const val PERMISSION = "android.permission.WRITE_SECURE_SETTINGS"
    private const val SWITCH = "adb_wifi_enabled"
    /** Android forgets a pairing that was not used for this long. 0 means never. */
    private const val KEY_LIFETIME = "adb_allowed_connection_time"

    fun permitted(context: Context): Boolean = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun mayTurnOn(context: Context): Boolean = DexPrefs(context).keepActivated && permitted(context)

    private fun global(context: Context, name: String): String? =
        runCatching { Settings.Global.getString(context.contentResolver, name) }.getOrNull()

    /** null where the phone does not say. */
    fun state(context: Context): Boolean? = when (global(context, SWITCH)) { "1" -> true; "0" -> false; else -> null }

    fun isOn(context: Context): Boolean = state(context) == true

    /** Without them there is no Wireless debugging to turn on. A phone on which they never were on has no value at all. */
    fun developerOptions(context: Context): Boolean = DeveloperOptionsPolicy.on(
        global(context, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED), global(context, Settings.Global.ADB_ENABLED),
        global(context, SWITCH), DexPrefs(context).developerOptionsConfirmed)

    /** Wireless debugging needs a Wi-Fi network; the direct connection to a head unit is not one. */
    fun onWifi(context: Context): Boolean = runCatching {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        manager.allNetworks.any { network ->
            manager.getNetworkCapabilities(network)?.let {
                it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } == true
        }
    }.getOrDefault(false)

    /**
     * Android takes the switch back at once if the phone has no Wi-Fi, and while it asks the user about a network it
     * does not know. So only a switch that stays on counts. It is set once: a second time would ask again.
     */
    fun turnOnAndWait(context: Context, timeoutMs: Long, checkActive: () -> Unit): Boolean {
        if (isOn(context)) return true
        if (!mayTurnOn(context) || !onWifi(context)) return false
        val written = runCatching { Settings.Global.putInt(context.contentResolver, SWITCH, 1) }
        AppLog.i("PHONE wireless debugging switched on by NewEra: written=${written.getOrDefault(false)}", false)
        if (written.getOrDefault(false) != true) return false
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        var since = 0L
        while (SystemClock.elapsedRealtime() < deadline) {
            checkActive()
            val now = SystemClock.elapsedRealtime()
            if (state(context) == null) { Thread.sleep(1_500); return true }
            if (!isOn(context)) since = 0L
            else if (since == 0L) since = now
            else if (now - since >= 1_000) return true
            Thread.sleep(100)
        }
        return state(context) != false // A phone that does not say is asked by the connection itself.
    }

    /** The user's switch. Off gives Android's own value back and stops everything that runs after a restart. */
    fun keep(context: Context, on: Boolean) {
        val prefs = DexPrefs(context)
        check(!on || permitted(context)) { "Android has not granted the permission" }
        if (permitted(context)) runCatching {
            if (on && !prefs.keepActivated) {
                prefs.keyLifetimeBefore = global(context, KEY_LIFETIME) ?: DexPrefs.ANDROID_DEFAULT
                Settings.Global.putLong(context.contentResolver, KEY_LIFETIME, 0L)
            } else if (!on && prefs.keyLifetimeBefore != null) {
                Settings.Global.putString(context.contentResolver, KEY_LIFETIME,
                    prefs.keyLifetimeBefore.takeIf { it != DexPrefs.ANDROID_DEFAULT })
                prefs.keyLifetimeBefore = null
            }
        }.onFailure { AppLog.e("PHONE pairing lifetime", it) }
        prefs.keepActivated = on
        context.packageManager.setComponentEnabledSetting(ComponentName(context, ReactivationReceiver::class.java),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP)
        if (!on) Reactivation.disarm(context)
    }
}

internal object DeveloperOptionsPolicy {
    /** A clear "off" counts. What still runs says something only on a phone that does not report the switch itself. */
    fun on(developer: String?, usbDebugging: String?, wirelessDebugging: String?, confirmed: Boolean): Boolean =
        developer == "1" || developer != "0" && (usbDebugging == "1" || wirelessDebugging == "1") || confirmed

    /** The row that is tapped 7 times has another place on some phones. */
    fun whereToTap(manufacturer: String): String = when (manufacturer.trim().lowercase(java.util.Locale.ROOT)) {
        "samsung" -> "Open “Software information”, then tap “Build number” 7 times."
        "xiaomi", "redmi", "poco" -> "Tap “OS version” (or “MIUI version”) 7 times."
        "oppo", "realme", "oneplus" -> "Open “Version”, then tap “Build number” (or “Version number”) 7 times."
        "google" -> "Tap “Build number” 7 times."
        else -> "Tap “Build number” 7 times. Some phones keep it under “Software information”."
    }
}

/** What an activation on the phone needs, in the order in which a person can do it. */
internal object ActivationStepsPolicy {
    enum class Step(val title: String) {
        DEVELOPER_OPTIONS("Developer options"), WIFI("Wi-Fi"), WIRELESS_DEBUGGING("Wireless debugging"), CODE("Pairing code")
    }
    enum class State { DONE, NOW, LATER }
    data class Facts(val developerOptions: Boolean, val wifi: Boolean, val debugging: Boolean, val paired: Boolean,
        val switchesItself: Boolean = false, val readsCode: Boolean = false)

    fun done(step: Step, facts: Facts): Boolean = when (step) {
        Step.DEVELOPER_OPTIONS -> facts.developerOptions || facts.debugging
        // The switch may stay on after the phone has left its network, and then nothing answers behind it.
        Step.WIFI -> facts.wifi
        Step.WIRELESS_DEBUGGING -> facts.wifi && (facts.debugging || facts.switchesItself)
        Step.CODE -> facts.paired
    }

    fun next(facts: Facts): Step? = Step.entries.firstOrNull { !done(it, facts) }

    fun states(facts: Facts): Map<Step, State> = next(facts).let { next ->
        Step.entries.associateWith { if (done(it, facts)) State.DONE else if (it == next) State.NOW else State.LATER }
    }

    /** These have a page of their own. The activation itself leads through the other two. */
    fun blocker(facts: Facts): Step? = next(facts).takeIf { it == Step.DEVELOPER_OPTIONS || it == Step.WIFI }

    fun detail(step: Step, state: State, facts: Facts): String = when (step) {
        Step.DEVELOPER_OPTIONS -> if (state == State.DONE) "On" else "Android hides them. NewEra opens the right page"
        Step.WIFI -> if (state == State.DONE) "Connected" else "Any network will do, also one without internet"
        Step.WIRELESS_DEBUGGING -> when {
            facts.debugging -> "On"
            state == State.DONE || facts.readsCode -> "NewEra turns it on"
            else -> "One switch in Developer options"
        }
        Step.CODE -> when {
            state == State.DONE -> "Entered. It is not needed again"
            facts.readsCode -> "NewEra reads it from Android and enters it"
            else -> "6 digits from Android, typed once"
        }
    }

    /** Mobile data is on and everything looks connected, so the reason is said and not only the step. */
    const val WHY_WIFI = "Android activates NewEra over Wi-Fi only. Any network will do, also one without internet."

    /** Nothing is left to do by hand, so the button on the home page can activate without another page. */
    fun oneTap(facts: Facts): Boolean = next(facts) == null
}

package com.headswap.desk.dex

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import android.provider.Settings
import android.widget.LinearLayout
import com.headswap.desk.update.*
import com.newera.launcher.ui.Sheet

/** What NewEra may do on this phone, each with its own way there. Never request another package's grants. */
internal class DesktopPermissionList(private val activity: Activity, private val ui: DesktopSetupViews) {
    private val pm get() = activity.packageManager
    private fun pkgUri(pkg: String) = Uri.fromParts("package", pkg, null)
    private fun details(pkg: String) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri(pkg))
    private fun settings(vararg intents: Intent) {
        for (intent in intents) {
            try { activity.startActivity(intent); return } catch (_: android.content.ActivityNotFoundException) { }
            catch (_: SecurityException) { }
        }
        Sheet.Builder(activity).setMessage("On this phone, open the relevant item manually in Android settings.")
            .setPositiveButton("Got it", null).show()
    }
    private fun row(parent: LinearLayout, name: String, granted: Boolean?, reason: String,
        required: Boolean = true, action: () -> Unit) {
        ui.permission(parent, name, action).update(granted, reason, required)
    }
    private fun ask(permission: String) {
        asked = permission
        mightExplain = activity.shouldShowRequestPermissionRationale(permission)
        activity.requestPermissions(arrayOf(permission), REQUEST)
    }
    private fun runtime(needed: LinearLayout, more: LinearLayout, pkg: String) {
        @Suppress("DEPRECATION")
        val info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        val mine = pkg == activity.packageName
        info.requestedPermissions.orEmpty().distinct().forEach { permission ->
            @Suppress("DEPRECATION")
            val declared = try { pm.getPermissionInfo(permission, 0) } catch (_: PackageManager.NameNotFoundException) { return@forEach }
            if (declared.protection != PermissionInfo.PROTECTION_DANGEROUS ||
                (mine && permission == Manifest.permission.POST_NOTIFICATIONS)) return@forEach
            val localNetwork = mine && permission == "android.permission.ACCESS_LOCAL_NETWORK"
            val parent = if (localNetwork) needed else more
            val granted = pm.checkPermission(permission, pkg) == PackageManager.PERMISSION_GRANTED
            val (label, reason) = PermissionWords.of(permission)
            row(parent, label, granted, reason, required = localNetwork) {
                if (granted || !mine) settings(details(pkg))
                else ask(permission)
            }
        }
    }
    /**
     * Ordered by what activation needs first: debugging, then [afterDebugging] (e.g. desktop access),
     * notifications, then the rest. [RestrictedSettings] leads through what Android holds back.
     */
    fun headswap(parent: LinearLayout, afterDebugging: ((LinearLayout) -> Unit)? = null) {
        val pkg = activity.packageName
        val debug = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        val wireless = PhonePairingService.wirelessDebuggingIntent()
        val needed = ui.card(parent, "Needed").rows
        row(needed, "Wireless debugging", WirelessDebugging.state(activity),
            "Activates NewEra on this phone. It is turned on when needed",
            required = DexPrefs(activity).activationMethod == ActivationMethod.WIFI) {
            if (WirelessDebugging.developerOptions(activity)) settings(wireless, debug, Intent(Settings.ACTION_SETTINGS))
            else ActivationHelp.developerOptions(activity) { settings(wireless, debug, Intent(Settings.ACTION_SETTINGS)) }
        }
        val usbRequired = DesktopUsbDebugging.required(activity)
        fun usbDebugging(target: LinearLayout) = row(target, "USB debugging", when (DesktopUsbDebugging.state(activity)) {
            DesktopUsbDebuggingPolicy.State.ENABLED -> true
            DesktopUsbDebuggingPolicy.State.DISABLED -> false
            else -> null
        }, "Activates from a computer and restores the car screen over the cable", required = usbRequired) {
            if (WirelessDebugging.developerOptions(activity)) settings(debug, Intent(Settings.ACTION_SETTINGS))
            else ActivationHelp.developerOptions(activity) { settings(debug, Intent(Settings.ACTION_SETTINGS)) }
        }
        if (usbRequired) usbDebugging(needed)
        afterDebugging?.invoke(needed)
        val blocked = PhonePairingService.notificationBlock(activity, needsCode = true)
        row(needed, "NewEra notifications", blocked == null, when (blocked) {
            PairingNotificationBlock.CODE_CHANNEL -> "Turn on the “Pairing code entry” channel"
            PairingNotificationBlock.PROGRESS_CHANNEL -> "Turn on the “NewEra activation” channel"
            else -> "Shows the activation and takes the code"
        }) {
            if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                ask(Manifest.permission.POST_NOTIFICATIONS)
            else settings(PhonePairingService.notificationSettings(activity, blocked ?: PairingNotificationBlock.APP), details(pkg))
        }
        val more = ui.card(parent, "For more features").rows
        fun held(access: RestrictedSettings.Access, reason: String) =
            row(more, access.title, RestrictedSettings.granted(activity, access), reason, required = false) { RestrictedSettings.request(activity, access) }
        held(RestrictedSettings.Access.NOTIFICATIONS, "Navigation prompts on the instrument cluster and HUD")
        held(RestrictedSettings.Access.OVERLAY, "Darkens the phone over any app while the car shows NewEra")
        row(more, "Automatic pairing", AutomaticPairing.standsBy(activity),
            "Reads the pairing code through Accessibility. It is on only while a code is needed", required = false) {
            AutomaticPairing.allow(activity)
        }
        val battery = DesktopOnboardingActivity.batteryExempt(activity)
        row(more, "Unrestricted battery", battery, "Keeps the connection alive in the background", required = false) {
            if (battery) settings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), details(pkg))
            else DesktopOnboardingActivity.requestBatteryExemption(activity)
        }
        row(more, "Install updates", pm.canRequestPackageInstalls(), "Installs verified updates of NewEra", required = false) {
            settings(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkgUri(pkg)), details(pkg))
        }
        if (!usbRequired) usbDebugging(more)
        runtime(needed, more, pkg)
    }
    companion object {
        const val REQUEST = 1307
        private var asked: String? = null
        private var mightExplain = false
        /** For the activity's permission result. If Android did not ask, the tap leads to its settings instead of nowhere. */
        fun answered(activity: Activity, permissions: Array<out String>) {
            val permission = asked?.takeIf { it in permissions } ?: return
            asked = null
            val granted = activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
            if (!PermissionAnswer.withoutQuestion(granted, mightExplain, activity.shouldShowRequestPermissionRationale(permission))) return
            if (permission != Manifest.permission.POST_NOTIFICATIONS) { PermissionAnswer.openSettings(activity); return }
            try { activity.startActivity(PhonePairingService.notificationSettings(activity, PairingNotificationBlock.APP)) }
            catch (_: RuntimeException) { PermissionAnswer.openSettings(activity) }
        }
    }
}

/** Android names its permissions in the language of the phone. NewEra is English, and it says what it needs each one for. */
internal object PermissionWords {
    private val words = mapOf(
        "android.permission.ACCESS_LOCAL_NETWORK" to ("Local network" to "Finds the phone and the head unit on the local network"),
        Manifest.permission.BLUETOOTH_CONNECT to ("Bluetooth" to "Connects to a wireless head unit"),
        Manifest.permission.BLUETOOTH_SCAN to ("Bluetooth search" to "Finds a wireless head unit nearby"),
        Manifest.permission.NEARBY_WIFI_DEVICES to ("Nearby Wi-Fi devices" to "Connects to a wireless head unit"),
        Manifest.permission.RECORD_AUDIO to ("Microphone" to "Voice search on the car screen"),
        Manifest.permission.READ_PHONE_STATE to ("Phone state" to "Shows a call on the car screen"),
        Manifest.permission.CALL_PHONE to ("Place calls" to "Calls a number from the car screen"),
        Manifest.permission.ANSWER_PHONE_CALLS to ("Answer calls" to "Answers and ends calls from the car screen"),
        Manifest.permission.READ_CONTACTS to ("Contacts" to "Shows names and favorites on the car screen"),
        Manifest.permission.READ_CALL_LOG to ("Recent calls" to "Shows recent and missed calls on the car screen"),
        Manifest.permission.WRITE_CALL_LOG to ("Delete calls" to "Deletes a recent call when you choose Edit on the car screen"),
        Manifest.permission.POST_NOTIFICATIONS to ("Notifications" to "Shows the activation and takes the code"),
    )
    fun known(permission: String) = permission in words
    /** One that a library brings along gets its plain English name, never the words of the phone's language. */
    fun of(permission: String): Pair<String, String> = words[permission] ?: (permission.substringAfterLast('.').lowercase(java.util.Locale.ROOT)
        .replace('_', ' ').replaceFirstChar(Char::uppercaseChar) to "Managed in Android")
}

package com.headswap.desk.dex

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import android.provider.Settings
import android.widget.LinearLayout
import com.headswap.desk.cluster.ClusterNavigationListener
import com.headswap.desk.update.*

/** The wizard and Settings show the same grantable capabilities. Never request another package's grants. */
internal class DesktopPermissionList(private val activity: Activity, private val ui: DesktopSetupViews) {
    private val pm get() = activity.packageManager
    private fun pkgUri(pkg: String) = Uri.fromParts("package", pkg, null)
    private fun details(pkg: String) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri(pkg))
    private fun settings(vararg intents: Intent) {
        for (intent in intents) {
            try { activity.startActivity(intent); return } catch (_: android.content.ActivityNotFoundException) { }
            catch (_: SecurityException) { }
        }
        AlertDialog.Builder(activity).setMessage("On this phone, open the relevant item manually in Android settings.")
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
    /** Without [more], only what NewEra needs is listed. */
    private fun runtime(needed: LinearLayout, more: LinearLayout?, pkg: String) {
        @Suppress("DEPRECATION")
        val info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        val mine = pkg == activity.packageName
        info.requestedPermissions.orEmpty().distinct().forEach { permission ->
            @Suppress("DEPRECATION")
            val declared = try { pm.getPermissionInfo(permission, 0) } catch (_: PackageManager.NameNotFoundException) { return@forEach }
            if (declared.protection != PermissionInfo.PROTECTION_DANGEROUS ||
                (mine && permission == Manifest.permission.POST_NOTIFICATIONS)) return@forEach
            val localNetwork = mine && permission == "android.permission.ACCESS_LOCAL_NETWORK"
            val parent = if (localNetwork) needed else more ?: return@forEach
            val granted = pm.checkPermission(permission, pkg) == PackageManager.PERMISSION_GRANTED
            val label = labels[permission] ?: declared.loadLabel(pm).toString()
            row(parent, label, granted, when {
                localNetwork -> "Finds the phone and the head unit on the local network"
                permission == Manifest.permission.BLUETOOTH_CONNECT || permission == Manifest.permission.BLUETOOTH_SCAN ||
                    permission == Manifest.permission.NEARBY_WIFI_DEVICES ||
                    permission == Manifest.permission.ACCESS_COARSE_LOCATION || permission == Manifest.permission.ACCESS_FINE_LOCATION ->
                    "Connects to a wireless head unit"
                else -> "Managed in Android"
            }, required = localNetwork) {
                if (granted || !mine) settings(details(pkg))
                else ask(permission)
            }
        }
    }
    /**
     * Ordered by what activation needs first: debugging, then [afterDebugging] (e.g. desktop access),
     * notifications, restricted settings before the notification access they unlock, then the rest.
     */
    fun headswap(parent: LinearLayout, includeOptional: Boolean = true, afterDebugging: ((LinearLayout) -> Unit)? = null) {
        val pkg = activity.packageName
        val debug = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        val wireless = PhonePairingService.wirelessDebuggingIntent()
        val needed = ui.card(parent, "Needed", if (includeOptional) "" else "Everything else can be allowed later in Settings.").rows
        val wifi = runCatching { Settings.Global.getString(activity.contentResolver, "adb_wifi_enabled") }.getOrNull()
        row(needed, "Wireless debugging", when (wifi) { "1" -> true; "0" -> false; else -> null },
            "Activates NewEra on this phone with a 6-digit code",
            required = DexPrefs(activity).activationMethod == ActivationMethod.WIFI) {
            settings(wireless, debug, Intent(Settings.ACTION_SETTINGS))
        }
        val usb = DesktopUsbDebugging.state(activity)
        row(needed, "USB debugging", when (usb) {
            DesktopUsbDebuggingPolicy.State.ENABLED -> true
            DesktopUsbDebuggingPolicy.State.DISABLED -> false
            else -> null
        }, "Activates from a computer and restores the car screen over the cable",
            required = DesktopUsbDebugging.required(activity)) { settings(debug, Intent(Settings.ACTION_SETTINGS)) }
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
        if (!includeOptional) {
            runtime(needed, null, pkg)
            return
        }
        val more = ui.card(parent, "For more features").rows
        val component = ComponentName(activity, ClusterNavigationListener::class.java)
        val listenerGranted = activity.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component)
        val openListener = {
            settings(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString()), Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        val restricted = RestrictedSettings.status(activity)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) row(more, "Restricted settings", restricted,
            "Android asks for this before notification access",
            required = false) {
            if (restricted == true) RestrictedSettings.openAppInfo(activity) else RestrictedSettings.guide(activity) { openListener() }
        }
        row(more, "Notification access", listenerGranted,
            "Navigation prompts on the instrument cluster and HUD", required = false) {
            if (!listenerGranted && restricted == false) RestrictedSettings.guide(activity) { openListener() } else openListener()
        }
        // Do not ask for overlay permission for the currently unavailable notification shade.
        // Existing grants remain visible so users can review or revoke them.
        if (Settings.canDrawOverlays(activity)) row(more, "Display over other apps", true,
            "Not used any more. You can take it back", required = false) {
            settings(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri(pkg)), details(pkg))
        }
        val battery = DesktopOnboardingActivity.batteryExempt(activity)
        row(more, "Unrestricted battery", battery, "Keeps the connection alive in the background", required = false) {
            if (battery) settings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), details(pkg))
            else DesktopOnboardingActivity.requestBatteryExemption(activity)
        }
        row(more, "Install updates", pm.canRequestPackageInstalls(), "Installs verified updates of NewEra", required = false) {
            settings(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkgUri(pkg)), details(pkg))
        }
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
        private val labels = mapOf(
            Manifest.permission.ACCESS_COARSE_LOCATION to "Approximate location",
            Manifest.permission.ACCESS_FINE_LOCATION to "Precise location",
            Manifest.permission.READ_CONTACTS to "Contacts",
            Manifest.permission.READ_PHONE_STATE to "Phone state",
            Manifest.permission.BLUETOOTH_CONNECT to "Bluetooth",
            Manifest.permission.BLUETOOTH_SCAN to "Bluetooth search",
            Manifest.permission.NEARBY_WIFI_DEVICES to "Nearby Wi-Fi devices",
            Manifest.permission.POST_NOTIFICATIONS to "Show notifications",
            "android.permission.ACCESS_LOCAL_NETWORK" to "Local network",
        )
    }
}

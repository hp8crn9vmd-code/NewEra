package com.headswap.desk.dex

import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import com.headswap.desk.cluster.ClusterNavigationListener

/**
 * Android 13+ blocks notification access (and accessibility) for apps installed outside a store
 * until the user taps ⋮ → "Allow restricted settings" in App info. That switch is not a normal
 * permission, so it is read from its app-op and the user is guided to it before the blocked page.
 */
internal object RestrictedSettings {
    private const val OP = "android:access_restricted_settings"

    /** true: allowed, false: still restricted, null: not applicable or unknown on this phone. */
    fun allowed(context: Context): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val mode = runCatching {
            context.getSystemService(AppOpsManager::class.java)
                .unsafeCheckOpNoThrow(OP, Process.myUid(), context.packageName)
        }.getOrNull() ?: return null
        return RestrictedSettingsPolicy.allowed(mode)
    }

    fun notificationAccessGranted(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(context, ClusterNavigationListener::class.java))

    /** Shown only while it actually blocks something NewEra still needs. */
    fun blocking(context: Context): Boolean =
        RestrictedSettingsPolicy.blocking(allowed(context), notificationAccessGranted(context))

    fun guide(activity: Activity) {
        AlertDialog.Builder(activity).setTitle("Allow restricted settings")
            .setMessage("Android locks notification access for apps installed from a file.\n\n" +
                "1. In App info, tap ⋮ at the top right.\n2. Tap “Allow restricted settings” and confirm.\n3. Come back to NewEra.")
            .setNegativeButton("Later", null)
            .setPositiveButton("Open App info") { _, _ -> openAppInfo(activity) }
            .show()
    }

    fun openAppInfo(activity: Activity) {
        runCatching {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", activity.packageName, null)))
        }.onFailure { runCatching { activity.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    }
}

internal object RestrictedSettingsPolicy {
    /** MODE_ALLOWED (0) and MODE_DEFAULT (3) mean the switch is already on. */
    fun allowed(mode: Int): Boolean = mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT

    fun blocking(allowed: Boolean?, notificationAccessGranted: Boolean): Boolean =
        allowed == false && !notificationAccessGranted
}

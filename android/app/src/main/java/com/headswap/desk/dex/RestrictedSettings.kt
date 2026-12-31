package com.headswap.desk.dex

import android.app.Activity
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import com.headswap.desk.cluster.ClusterNavigationListener
import com.newera.launcher.ui.Sheet

/**
 * Android 13+ holds back notification access, and Android 15+ also display over other apps, for an app that was installed
 * from a file. The user lifts that with ⋮ → "Allow restricted settings" in App info. On most phones the menu item is there
 * only after Android has refused the access once, so NewEra opens the access first and looks at the result on the way back.
 */
internal object RestrictedSettings {
    enum class Access(val title: String) {
        NOTIFICATIONS("Notification access"), OVERLAY("Display over other apps"), PAIRING("Automatic pairing")
    }

    private const val OP = "android:access_restricted_settings"
    private const val PREFS = "restricted_settings"
    private const val HIDDEN = "card_hidden"

    private var wanted: Access? = null
    private var at = RestrictedSettingsPolicy.At.ASKED
    /** Gets the activity that is there by then: the one that asked may be gone. */
    private var answer: ((Activity, Boolean) -> Unit)? = null

    fun granted(context: Context, access: Access): Boolean = when (access) {
        Access.NOTIFICATIONS -> context.getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(context, ClusterNavigationListener::class.java))
        Access.OVERLAY -> Settings.canDrawOverlays(context)
        Access.PAIRING -> AutomaticPairing.enabled(context)
    }

    @Suppress("DEPRECATION") // the only way that Android 13 to 16 offer
    private fun hold(context: Context, access: Access): RestrictedSettingsPolicy.Hold {
        val since = if (access == Access.OVERLAY) 35 else Build.VERSION_CODES.TIRAMISU
        if (Build.VERSION.SDK_INT < since) return RestrictedSettingsPolicy.Hold.NONE
        return RestrictedSettingsPolicy.hold(runCatching {
            context.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(OP, Process.myUid(), context.packageName)
        }.getOrNull())
    }

    fun hideNotice(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(HIDDEN, true).apply()
    }

    fun noticeHidden(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(HIDDEN, false)

    /** The user wants this access. Everything after this tap is one path: the page, and only if Android refuses, the way out. */
    fun request(activity: Activity, access: Access, answer: ((Activity, Boolean) -> Unit)? = null) {
        wanted = null
        this.answer = answer
        if (granted(activity, access)) { openPage(activity, access); return }
        wanted = access
        at = RestrictedSettingsPolicy.At.ASKED
        go(activity, access)
    }

    /** From onResume: what became of the page that was opened. */
    fun returned(activity: Activity) {
        val access = wanted ?: return
        AutomaticPairing.returnTo = null
        if (at == RestrictedSettingsPolicy.At.ASKED) return // A sheet is in front.
        go(activity, access)
    }

    private fun go(activity: Activity, access: Access) {
        when (RestrictedSettingsPolicy.next(at, granted(activity, access), hold(activity, access))) {
            RestrictedSettingsPolicy.Next.DONE -> {
                Toast.makeText(activity, "${access.title} is on", Toast.LENGTH_SHORT).show()
                end(activity, true)
            }
            RestrictedSettingsPolicy.Next.PAGE -> openAccess(activity, access)
            RestrictedSettingsPolicy.Next.GUIDE -> guide(activity, access)
        }
    }

    private fun end(activity: Activity, on: Boolean) {
        val told = answer
        wanted = null
        answer = null
        told?.invoke(activity, on)
    }

    private fun openAccess(activity: Activity, access: Access) {
        at = RestrictedSettingsPolicy.At.PAGE
        openPage(activity, access)
    }

    private fun guide(activity: Activity, access: Access) {
        at = RestrictedSettingsPolicy.At.ASKED
        Sheet.Builder(activity).setTitle("${access.title} is still off")
            .setMessage("If Android answered “Restricted setting”, it holds this back because NewEra was installed from a file.\n\n" +
                "1. Open App info.\n2. Tap ⋮ at the top right.\n3. Tap “Allow restricted settings” and confirm.\n4. Come back. NewEra opens the page again.")
            .setNegativeButton(if (access == Access.PAIRING) "Enter the code by hand" else "Later") { _, _ -> end(activity, false) }
            .setOnCancelListener { wanted = null; answer = null }
            .setNeutralButton("Try again") { _, _ -> openAccess(activity, access) }
            .setPositiveButton("Open App info") { _, _ ->
                at = RestrictedSettingsPolicy.At.APP_INFO
                openAppInfo(activity)
            }.show()
    }

    private fun openPage(activity: Activity, access: Access) {
        val app = Uri.fromParts("package", activity.packageName, null)
        val pages = when (access) {
            Access.NOTIFICATIONS -> listOf(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(activity, ClusterNavigationListener::class.java).flattenToString()),
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            Access.OVERLAY -> listOf(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app))
            Access.PAIRING -> {
                // The service itself leads back as soon as it is on.
                AutomaticPairing.returnTo = activity.javaClass
                listOf(ActivationHelp.page(Settings.ACTION_ACCESSIBILITY_SETTINGS,
                    ComponentName(activity, PairingCodeReader::class.java).flattenToString()), Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        for (page in pages) if (runCatching { activity.startActivity(page) }.isSuccess) return
        openAppInfo(activity)
    }

    private fun openAppInfo(activity: Activity) {
        runCatching {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", activity.packageName, null)))
        }.onFailure { runCatching { activity.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    }
}

internal object RestrictedSettingsPolicy {
    /** [REFUSED]: Android has already said no once, so its menu item is there. Many phones do not report anything. */
    enum class Hold { NONE, SILENT, REFUSED }
    enum class At { ASKED, PAGE, APP_INFO }
    enum class Next { DONE, PAGE, GUIDE }

    fun hold(mode: Int?): Hold = when (mode) {
        null, AppOpsManager.MODE_ALLOWED, AppOpsManager.MODE_DEFAULT -> Hold.NONE
        AppOpsManager.MODE_IGNORED -> Hold.REFUSED
        else -> Hold.SILENT
    }

    fun next(at: At, granted: Boolean, hold: Hold): Next = when {
        granted -> Next.DONE
        hold == Hold.REFUSED -> Next.GUIDE // The page would only refuse again.
        at == At.PAGE -> Next.GUIDE
        else -> Next.PAGE
    }

    /** Only somebody who wants the prompts is asked, and only until it works or is dismissed. */
    fun notice(wanted: Boolean, granted: Boolean, hidden: Boolean): Boolean = wanted && !granted && !hidden
}

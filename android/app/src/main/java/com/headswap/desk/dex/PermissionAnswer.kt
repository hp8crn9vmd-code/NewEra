package com.headswap.desk.dex

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import com.newera.launcher.ui.Sheet

/**
 * Android asks for a permission at most twice. After that it refuses at once, without a question, and only the
 * settings of the app can allow it. A button that does nothing but ask would then seem broken.
 */
internal object PermissionAnswer {
    /** [mayExplain]: what Android says about explaining the request. It is true only between a first and a second refusal. */
    fun onlyInSettings(granted: Boolean, mayExplain: Boolean): Boolean = !granted && !mayExplain

    /** No answer at all: something came in between before the person could answer. That is not a refusal. */
    fun interrupted(results: IntArray): Boolean = results.isEmpty()

    /** Whether Android refused without having asked: it would not have explained the request before, either. */
    fun withoutQuestion(granted: Boolean, mightExplain: Boolean, mayExplain: Boolean): Boolean =
        !mightExplain && onlyInSettings(granted, mayExplain)

    fun onlyInSettings(activity: Activity, permissions: List<String>): Boolean = permissions.any {
        onlyInSettings(activity.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED,
            activity.shouldShowRequestPermissionRationale(it))
    }

    fun openSettings(activity: Activity) {
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null))
        try { activity.startActivity(details) }
        catch (_: RuntimeException) {
            Sheet.Builder(activity).setMessage("Open Android settings → Apps → NewEra → Permissions.")
                .setPositiveButton("Got it", null).show()
        }
    }
}

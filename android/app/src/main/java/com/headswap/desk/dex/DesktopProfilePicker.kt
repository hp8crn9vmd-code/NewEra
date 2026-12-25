package com.headswap.desk.dex

import android.app.Activity
import android.app.AlertDialog
import android.widget.CheckBox
import com.headswap.desk.component.DesktopComponentEntry
import com.headswap.desk.component.DesktopComponents

/** Profile names belong to the phone UI. Independent profiles run on the Android Desktop engine. */
internal object DesktopProfilePicker {
    fun name(entry: DesktopComponentEntry) = entry.label

    fun show(activity: Activity, currentMode: Int, unlocked: () -> Boolean, apply: (Int, DesktopComponentEntry?, Boolean) -> Unit) {
        val installed = DesktopComponents.list(activity)
        val selected = DesktopComponents.selected(activity).takeIf { currentMode == DesktopModePolicy.ANDROID_DESKTOP }
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        var checked = -1

        fun row(label: String, active: Boolean, action: () -> Unit) {
            if (active) checked = labels.size
            labels += label
            actions += action
        }
        fun builtin(label: String, mode: Int) =
            row(label, selected == null && currentMode == mode) { if (unlocked()) apply(mode, null, false) }
        fun choose(entry: DesktopComponentEntry) {
            if (!unlocked()) return
            if (entry.builtIn) { apply(DesktopModePolicy.ANDROID_DESKTOP, entry, true); return }
            if (entry == selected && !entry.dashboard) return
            val media = if (entry.dashboard) CheckBox(activity).apply {
                text = "Allow showing the current track and cover art and controlling playback"
                isChecked = DesktopComponents.mediaAllowed(activity, entry)
            } else null
            val dialog = AlertDialog.Builder(activity).setTitle("Use the ${name(entry)} profile?")
                .setMessage("App: ${entry.appLabel}\nPackage: ${entry.packageName}\nActivity: ${entry.componentName.className}\nVersion: ${entry.versionName} (${entry.versionCode})\nCertificate SHA-256:\n${entry.signerSha256.sorted().joinToString("\n")}\n\nThe profile will be able to show its own interface and request opening regular apps in the head unit window.")
                .setPositiveButton("Use") { _, _ -> if (unlocked()) apply(DesktopModePolicy.ANDROID_DESKTOP, entry, media?.isChecked == true) }
                .setNegativeButton("Cancel", null)
            if (media != null) dialog.setView(media)
            dialog.show()
        }
        builtin("Android Desktop", DesktopModePolicy.ANDROID_DESKTOP)
        for (entry in installed.filter { it.builtIn })
            row(name(entry), selected?.componentName == entry.componentName) { choose(entry) }
        if (SamsungDexCapability.isAvailable(activity)) builtin("Samsung DeX · Shizuku", DesktopModePolicy.SAMSUNG_DEX)
        for (entry in installed.filterNot { it.builtIn || it.modeId == "carbridge" }) {
            row("${name(entry)} · ${entry.packageName}", selected?.componentName == entry.componentName) { choose(entry) }
        }
        AlertDialog.Builder(activity).setTitle("Desktop profile")
            .setSingleChoiceItems(labels.toTypedArray(), checked) { dialog, index ->
                dialog.dismiss()
                if (unlocked()) actions[index]()
            }.setNegativeButton("Cancel", null).show()
    }
}

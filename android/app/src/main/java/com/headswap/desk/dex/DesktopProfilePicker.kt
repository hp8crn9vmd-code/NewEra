package com.headswap.desk.dex

import android.app.Activity
import android.widget.CheckBox
import com.headswap.desk.component.DesktopComponentEntry
import com.headswap.desk.component.DesktopComponents
import com.newera.launcher.ui.Sheet

/** Profile names belong to the phone UI. Independent profiles run on the Android Desktop engine. */
internal object DesktopProfilePicker {
    /** One car screen to choose from: its name, what it is for, and its picture. */
    class Profile(val name: String, val detail: String, val art: CarScreenArt.Kind, val selected: Boolean, val choose: () -> Unit)

    fun name(entry: DesktopComponentEntry) = entry.label

    fun detail(mode: Int, entry: DesktopComponentEntry?): String = when {
        mode == DesktopModePolicy.SAMSUNG_DEX -> "Samsung's desktop with its own windows"
        entry == null -> "A calm desktop with a dock on the left and room for six of your apps"
        entry.builtIn -> "Nine cards for your apps, with all open ones in a bar below"
        else -> "A separate app: ${entry.appLabel}"
    }

    fun art(mode: Int, entry: DesktopComponentEntry?): CarScreenArt.Kind = when {
        mode == DesktopModePolicy.SAMSUNG_DEX -> CarScreenArt.Kind.SAMSUNG_DEX
        entry == null -> CarScreenArt.Kind.ANDROID_DESKTOP
        entry.builtIn -> CarScreenArt.Kind.LAUNCHER
        else -> CarScreenArt.Kind.OTHER
    }

    fun list(activity: Activity, currentMode: Int, unlocked: () -> Boolean, apply: (Int, DesktopComponentEntry?, Boolean) -> Unit): List<Profile> {
        val installed = DesktopComponents.list(activity)
        val selected = DesktopComponents.selected(activity).takeIf { currentMode == DesktopModePolicy.ANDROID_DESKTOP }
        fun own(name: String, mode: Int, note: String = "") = Profile(name, detail(mode, null) + note, art(mode, null),
            selected == null && currentMode == mode) { if (unlocked()) apply(mode, null, false) }
        fun component(entry: DesktopComponentEntry) = Profile(name(entry), detail(DesktopModePolicy.ANDROID_DESKTOP, entry),
            art(DesktopModePolicy.ANDROID_DESKTOP, entry), selected?.componentName == entry.componentName) {
            if (unlocked()) {
                if (entry.builtIn) apply(DesktopModePolicy.ANDROID_DESKTOP, entry, true)
                else if (entry != selected || entry.dashboard) confirm(activity, entry, unlocked, apply)
            }
        }
        return buildList {
            add(own("Android Desktop", DesktopModePolicy.ANDROID_DESKTOP))
            installed.filter { it.builtIn }.forEach { add(component(it)) }
            if (SamsungDexCapability.isAvailable(activity)) add(own("Samsung DeX", DesktopModePolicy.SAMSUNG_DEX, ". Needs Shizuku"))
            installed.filterNot { it.builtIn || it.modeId == "carbridge" }.forEach { add(component(it)) }
        }
    }

    /** A separate app is named in full, with its certificate, before it may draw on the car screen. */
    private fun confirm(activity: Activity, entry: DesktopComponentEntry, unlocked: () -> Boolean, apply: (Int, DesktopComponentEntry?, Boolean) -> Unit) {
        val media = if (entry.dashboard) CheckBox(activity).apply {
            text = "Allow showing the current track and cover art and controlling playback"
            isChecked = DesktopComponents.mediaAllowed(activity, entry)
        } else null
        val dialog = Sheet.Builder(activity).setTitle("Use the ${name(entry)} profile?")
            .setMessage("App: ${entry.appLabel}\nPackage: ${entry.packageName}\nActivity: ${entry.componentName.className}\nVersion: ${entry.versionName} (${entry.versionCode})\nCertificate SHA-256:\n${entry.signerSha256.sorted().joinToString("\n")}\n\nThe profile will be able to show its own interface and request opening regular apps in the head unit window.")
            .setPositiveButton("Use") { _, _ -> if (unlocked()) apply(DesktopModePolicy.ANDROID_DESKTOP, entry, media?.isChecked == true) }
            .setNegativeButton("Cancel", null)
        if (media != null) dialog.setView(media)
        dialog.show()
    }

    fun show(activity: Activity, ui: DesktopSetupViews, currentMode: Int, unlocked: () -> Boolean,
        apply: (Int, DesktopComponentEntry?, Boolean) -> Unit) {
        val profiles = list(activity, currentMode, unlocked, apply)
        ui.choose("Car screen", profiles.map { DesktopSetupViews.Option(it.name, it.detail, it.art) },
            profiles.indexOfFirst { it.selected }) { index -> if (unlocked()) profiles[index].choose() }
    }
}

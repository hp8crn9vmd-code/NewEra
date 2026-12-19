package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.TextView
import com.headswap.desk.dex.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Disposable-emulator fixture only: restores every preference and never grants component access. */
internal object FirstRunProbe {
    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        var outcome = Activity.RESULT_CANCELED
        var saved: Map<String, *>? = null
        var store: SharedPreferences? = null
        var componentStore: SharedPreferences? = null
        var savedComponents: Map<String, *>? = null
        val activities = mutableListOf<Activity>()
        val monitors = mutableListOf<Instrumentation.ActivityMonitor>()
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator only" }
            check(!PhonePairingService.active && !DelegatedDesktopAccess.ownsActivation) { "Stop the test activation first" }
            val context = test.targetContext
            store = context.getSharedPreferences("headswap_dex", Context.MODE_PRIVATE)
            saved = store.all
            componentStore = context.getSharedPreferences("desktop_component_trust_v1", Context.MODE_PRIVATE)
            savedComponents = componentStore.all
            check(store.edit().clear().commit())
            fun monitor(type: Class<out Activity>) = test.addMonitor(type.name, null, false).also(monitors::add)
            fun opened(monitor: Instrumentation.ActivityMonitor): Activity =
                checkNotNull(test.waitForMonitorWithTimeout(monitor, 6000)) { "Expected Activity did not open" }
                    .also { activities.add(it); awaitWindow(test, it.window.decorView) }

            val wizardMonitor = monitor(DesktopOnboardingActivity::class.java)
            // Exercise the actual phone launcher, including automatic first-run routing.
            val main = test.startActivitySync(Intent(context, DexSetupActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)).also(activities::add)
            var wizard = opened(wizardMonitor)
            val prefs = DexPrefs(context)
            check(prefs.desktopMode == DesktopModePolicy.ANDROID_DESKTOP)
            check(prefs.initialSetupInProgress && !prefs.initialSetupAutoPending && !prefs.initialSetupCompleted)
            onUi(test) {
                val root = wizard.window.decorView
                check(root.hasText("Set up NewEra"))
                check(root.nodes().any { it.isShown && it.contentDescription?.toString() == "Desktop: Android Desktop" })
                check(root.button("Continue to permissions").isEnabled)
            }
            result.putString("firstLaunch", "Actual launcher automatically opens setup; clean default is built-in Android Desktop")

            val listenersBefore = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            val activationMonitor = monitor(DesktopWizardActivationActivity::class.java)
            onUi(test) {
                wizard.window.decorView.button("Continue to permissions").performClick()
                val page = wizard.window.decorView
                check(page.hasText("Permissions"))
                check(page.hasText("Wireless debugging (Wi-Fi)") && page.hasText("USB debugging"))
                check(page.hasText("NewEra notifications"))
                check(page.hasText("Other feature permissions can be managed later in Settings."))
                check(!page.hasText("NewEra notification access") && !page.hasText("Install updates"))
                check(!page.hasText("Existing overlay access"))
                check(page.button("Back").isEnabled)
                page.button("Continue to activation").performClick()
            }
            check(Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") == listenersBefore) {
                "Viewing setup permissions must not grant notification listener access"
            }
            result.putString("permissions", "Required setup steps visible, optional grants deferred; listener state unchanged")

            var activation = opened(activationMonitor)
            val backMonitor = monitor(DesktopOnboardingActivity::class.java)
            onUi(test) {
                val page = activation.window.decorView
                check(page.hasText("Initial setup · 3 of 3") && page.hasText("Activation"))
                check(!page.button("Finish setup").isEnabled)
                check(page.button("Close setup").isShown)
                page.nodes().first { it.isShown && it.contentDescription?.toString() == "Back" }.performClick()
            }
            wizard = opened(backMonitor)
            check(prefs.initialSetupStep == 1 && !prefs.initialSetupCompleted)
            val again = monitor(DesktopWizardActivationActivity::class.java)
            onUi(test) { wizard.window.decorView.button("Continue to activation").performClick() }
            activation = opened(again)
            check(prefs.initialSetupStep == 2 && prefs.initialSetupReviewed && prefs.initialSetupInProgress)
            result.putString("flow", "Required permissions, activation finish gate and Back to permissions")
            onUi(test) { activation.finish() }
            awaitWindow(test, main.window.decorView)
            val resumed = monitor(DesktopWizardActivationActivity::class.java)
            onUi(test) { main.startActivity(Intent(context, DesktopOnboardingActivity::class.java)) }
            activation = opened(resumed)
            onUi(test) {
                check(!activation.window.decorView.button("Finish setup").isEnabled)
                activation.window.decorView.button("Close setup").performClick()
            }
            check(!prefs.initialSetupInProgress && !prefs.initialSetupCompleted)
            result.putString("resume", "Activation step survives Activity replacement; explicit close does not claim completion")

            // An existing installation that never stored a profile keeps the original built-in one.
            onUi(test) { activities.forEach(Activity::finish) }
            test.waitForIdleSync()
            check(store.edit().clear().putInt("desktop_bitrate_mbps", 7).commit())
            check(DexPrefs(context).desktopMode == DesktopModePolicy.ANDROID_DESKTOP)
            check(!DexPrefs(context).initialSetupAutoPending)
            for (mode in listOf(DesktopModePolicy.SAMSUNG_DEX, DesktopModePolicy.DRIVEDECK, DesktopModePolicy.ANDROID_DESKTOP)) {
                check(store.edit().clear().putInt("desktop_mode", mode).commit())
                val expected = if (mode == DesktopModePolicy.SAMSUNG_DEX) mode else DesktopModePolicy.ANDROID_DESKTOP
                check(DexPrefs(context).desktopMode == expected && !DexPrefs(context).initialSetupAutoPending)
            }
            result.putString("migration", "Implicit and explicit built-in profiles preserved; removed DriveDeck safely maps to Android Desktop")
            outcome = Activity.RESULT_OK
        } catch (error: Throwable) {
            result.putString("error", android.util.Log.getStackTraceString(error))
        } finally {
            monitors.forEach(test::removeMonitor)
            onUi(test) { activities.forEach(Activity::finish) }
            test.waitForIdleSync()
            if (saved != null && store != null) restore(store, saved)
            if (savedComponents != null && componentStore != null) restore(componentStore, savedComponents)
        }
        test.finish(outcome, result)
    }

    private fun restore(store: SharedPreferences, values: Map<String, *>) {
        val editor = store.edit().clear()
        for ((key, value) in values) when (value) {
            is String -> editor.putString(key, value)
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
        }
        check(editor.commit()) { "Unable to restore emulator preferences" }
    }
    private fun View.nodes(): Sequence<View> = sequence {
        yield(this@nodes)
        if (this@nodes is ViewGroup) for (i in 0 until childCount) yieldAll(getChildAt(i).nodes())
    }
    private fun View.hasText(value: String) = nodes().filterIsInstance<TextView>().any { it.isShown && it.text.toString() == value }
    private fun View.button(value: String) = nodes().filterIsInstance<Button>().first { it.isShown && it.text == value }
    private fun onUi(test: Instrumentation, action: () -> Unit) {
        var failure: Throwable? = null
        test.runOnMainSync { failure = runCatching(action).exceptionOrNull() }
        failure?.let { throw it }
    }
    private fun awaitWindow(test: Instrumentation, root: View) {
        val ready = CountDownLatch(1)
        fun inspect() { if (root.isAttachedToWindow && root.isShown && root.hasWindowFocus()) ready.countDown() }
        val focus = ViewTreeObserver.OnWindowFocusChangeListener { inspect() }
        val layout = ViewTreeObserver.OnGlobalLayoutListener { inspect() }
        onUi(test) {
            root.viewTreeObserver.addOnWindowFocusChangeListener(focus)
            root.viewTreeObserver.addOnGlobalLayoutListener(layout)
            inspect()
        }
        try { check(ready.await(6, TimeUnit.SECONDS)) { "Expected foreground Activity window" }; test.waitForIdleSync() }
        finally { onUi(test) {
            root.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
            root.viewTreeObserver.removeOnGlobalLayoutListener(layout)
        } }
    }
}

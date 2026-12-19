package com.headswap.desk.gemini

import android.app.ActivityOptions
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentSender
import android.os.Bundle
import android.view.Display
import com.headswap.desk.AppLog
import com.headswap.desk.dex.DexPrefs

/** Hosts Google's own Gemini home-screen widget, so its Live button can start Live directly. */
internal object GeminiWidget {
    /** Stable host id for this app's single widget slot. */
    const val HOST_ID = 0x4E45

    fun host(context: Context) = AppWidgetHost(context.applicationContext, HOST_ID)

    fun providers(context: Context): List<AppWidgetProviderInfo> {
        val manager = AppWidgetManager.getInstance(context) ?: return emptyList()
        val all = runCatching { manager.installedProviders }.getOrDefault(emptyList())
            .filter { it.provider.packageName in GeminiLivePolicy.PACKAGES }
        val pm = context.packageManager
        val labelled = all.associateBy { info ->
            GeminiLivePolicy.Provider(info.provider.packageName, info.provider.className,
                runCatching { info.loadLabel(pm) }.getOrNull().orEmpty())
        }
        return GeminiLivePolicy.geminiProviders(labelled.keys.toList()).mapNotNull(labelled::get)
    }

    fun installed(context: Context): Boolean = providers(context).isNotEmpty() || runCatching {
        context.packageManager.getApplicationInfo(GeminiLivePolicy.GEMINI_PACKAGE, 0).enabled }.getOrDefault(false)

    /** The bound widget id, or null when none is bound or Gemini removed its widget. */
    fun boundId(context: Context): Int? {
        val id = DexPrefs(context).geminiWidgetId.takeIf { it > 0 } ?: return null
        val info = runCatching { AppWidgetManager.getInstance(context).getAppWidgetInfo(id) }.getOrNull()
        return id.takeIf { info != null && info.provider.packageName in GeminiLivePolicy.PACKAGES }
    }

    fun forget(context: Context) {
        val prefs = DexPrefs(context)
        val id = prefs.geminiWidgetId
        if (id > 0) runCatching { host(context).deleteAppWidgetId(id) }
        prefs.geminiWidgetId = -1
    }

    /**
     * Creates the widget view for the car screen. Taps on it are redirected to the phone display:
     * Gemini then runs on the phone, its audio goes through the car, and the car keeps its map.
     */
    fun createView(context: Context, host: AppWidgetHost, id: Int): AppWidgetHostView? {
        val info = AppWidgetManager.getInstance(context).getAppWidgetInfo(id) ?: return null
        return runCatching { host.createView(PhoneLaunchContext(context), id, info) }
            .onFailure { AppLog.i("GEMINI WIDGET: view unavailable (${it.javaClass.simpleName})", false) }
            .getOrNull()
    }

    /** RemoteViews starts a widget's PendingIntent through its view's Context; this pins it to the phone. */
    private class PhoneLaunchContext(base: Context) : ContextWrapper(base) {
        override fun startIntentSender(intent: IntentSender, fillInIntent: Intent?, flagsMask: Int,
                                       flagsValues: Int, extraFlags: Int, options: Bundle?) {
            val phone = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).apply {
                if (android.os.Build.VERSION.SDK_INT >= 34) {
                    @Suppress("DEPRECATION")
                    setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                }
            }.toBundle()
            val merged = Bundle(options ?: Bundle()).apply { putAll(phone) }
            AppLog.i("GEMINI WIDGET: tap opens Gemini on the phone", false)
            super.startIntentSender(intent, fillInIntent, flagsMask, flagsValues, extraFlags, merged)
        }
    }
}

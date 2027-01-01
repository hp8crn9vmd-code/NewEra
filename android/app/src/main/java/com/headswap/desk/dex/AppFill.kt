package com.headswap.desk.dex

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.IBinder
import com.headswap.desk.AppLog

/**
 * Most phone apps ask for an upright screen. On a wide car screen Android then shows a strip of them between two black
 * areas, or turns the whole window. Android has switches against that for large screens, one app at a time, and they
 * neither change nor restart the app. They are on for the apps that the driver opens, and only while the car is connected:
 * on the phone itself such an app should turn as it always did.
 */
@SuppressLint("PrivateApi", "BlockedPrivateApi")
internal object AppFill {
    /** What the shell may do and NewEra borrows for the moment of the call. */
    val PERMISSIONS = listOf("android.permission.OVERRIDE_COMPAT_CHANGE_CONFIG_ON_RELEASE_BUILD",
        "android.permission.INTERACT_ACROSS_USERS_FULL")
    const val SHAPE_PERMISSION = "android.permission.SET_ORIENTATION"

    /** android.content.pm.ActivityInfo: a page without a wish takes any shape, and so does a page with one. */
    private const val UNDEFINED_TO_ANY = 265451093L
    private const val WISH_TO_ANY = 265464455L
    private val changes = setOf(UNDEFINED_TO_ANY, WISH_TO_ANY)

    private fun service(name: String, type: String): Pair<Class<*>, Any> {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, name)
        return Class.forName(type) to checkNotNull(Class.forName("$type\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder))
    }

    /** In a process that holds [PERMISSIONS]. Android keeps a switch until it is taken back, even after a restart of the phone. */
    fun switch(packages: Collection<String>, on: Boolean) {
        if (packages.isEmpty()) return
        packages.forEach(EmbeddedDisplayPolicy::requirePackage)
        val (type, platform) = service("platform_compat", "com.android.internal.compat.IPlatformCompat")
        val (call, config) = if (on) {
            val builder = Class.forName("android.app.compat.PackageOverride\$Builder")
            val enabled = builder.getMethod("build").invoke(builder.getMethod("setEnabled", Boolean::class.javaPrimitiveType)
                .invoke(builder.getConstructor().newInstance(), true))
            val kind = Class.forName("com.android.internal.compat.CompatibilityOverrideConfig")
            type.getMethod("putOverridesOnReleaseBuilds", kind, String::class.java) to
                kind.getConstructor(Map::class.java).newInstance(changes.associateWith { enabled })
        } else {
            val kind = Class.forName("com.android.internal.compat.CompatibilityOverridesToRemoveConfig")
            type.getMethod("removeOverridesOnReleaseBuilds", kind, String::class.java) to kind.getConstructor(Set::class.java).newInstance(changes)
        }
        var failure: Throwable? = null
        // An app that is gone by now must not keep the switch of the next one.
        for (app in packages) runCatching { call.invoke(platform, config, app) }.onFailure { failure = it.cause ?: it }
        failure?.let { throw it }
    }

    /** The window of an app keeps the shape of the car screen, whatever a page in it asks for. Needs [SHAPE_PERMISSION]. */
    fun keepShape(displayId: Int, ownerUid: Int) {
        ShellDisplayIme.requireOwned(displayId, ownerUid)
        val (type, windows) = service("window", "android.view.IWindowManager")
        type.getMethod("setIgnoreOrientationRequest", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType).invoke(windows, displayId, true)
    }

    /**
     * Which apps have the switch. Written down before it is set: should NewEra end in between, the next activation or
     * connection takes it back.
     */
    class Record(context: Context) {
        private val prefs = context.applicationContext.getSharedPreferences("headswap_app_fill", Context.MODE_PRIVATE)
        private val apps: Set<String> get() = prefs.getStringSet(APPS, null).orEmpty().toSet()

        /**
         * [switch] runs with the rights of the activation or of Shizuku. That an app is written down does not say that Android
         * took its switch: what was refused, or belongs to an earlier connection, is asked for again.
         */
        @SuppressLint("ApplySharedPref") // It must be on the disk before Android hears of it.
        @Synchronized fun opened(app: String, switch: (List<String>, Boolean) -> Unit) {
            if (app in taken) return
            if (app !in apps) prefs.edit().putStringSet(APPS, apps + app).commit()
            switch(listOf(app), true)
            taken += app
        }

        @Synchronized fun ended(switch: (List<String>, Boolean) -> Unit) {
            val last = apps
            taken.clear()
            if (last.isEmpty()) return
            switch(last.toList(), false)
            prefs.edit().remove(APPS).apply()
            AppLog.i("APP SHAPES: ${last.size} apps turn on the phone as before", false)
        }

        private companion object {
            const val APPS = "apps"
            /** Which switches Android took since this process began. */
            val taken: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        }
    }

    /** After an activation: what a connection that ended without a word has left behind. */
    fun tidy(context: Context) {
        runCatching { Record(context).ended { apps, on -> DelegatedDesktopInstrumentation.lending(PERMISSIONS) { switch(apps, on) } } }
            .onFailure { AppLog.i("APP SHAPES: not taken back: ${it.javaClass.simpleName}, Android ${Build.VERSION.SDK_INT}", false) }
    }
}

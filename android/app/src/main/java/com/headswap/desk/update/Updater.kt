package com.headswap.desk.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import com.headswap.desk.AppLog
import com.headswap.desk.BuildConfig
import com.headswap.desk.R
import com.headswap.desk.ui.UiText
import com.newera.launcher.ui.Sheet

class UpdatePrefs(ctx: Context) {
    // Never migrate the old "update" store: its versions, URLs and dismissals belong to upstream AA.
    private val sp = ctx.getSharedPreferences("desktop_updates", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", true)
        set(v) = sp.edit().putBoolean("enabled", v).apply()
    var lastCheck: Long
        get() = sp.getLong("lastCheck", 0)
        set(v) = sp.edit().putLong("lastCheck", v).apply()
    var dismissed: String
        get() = sp.getString("dismissed", "") ?: ""
        set(v) = sp.edit().putString("dismissed", v).apply()

    /** The last answer from GitHub; [lastCheck] also moves when a check failed. */
    var answeredAt: Long
        get() = sp.getLong("answeredAt", 0)
        set(v) = sp.edit().putLong("answeredAt", v).apply()

    fun save(r: UpdateLogic.Release?) = sp.edit().putString("tag", r?.tag).putString("apkName", r?.apkName)
        .putString("notes", r?.notes).putLong("bytes", r?.bytes ?: 0).apply()
    fun release(): UpdateLogic.Release? {
        val saved = sp.all
        return UpdateLogic.Release.fromTag(saved["tag"] as? String, saved["apkName"] as? String,
            saved["notes"] as? String ?: "", saved["bytes"] as? Long ?: 0)
    }

    fun saveInstalledNotes(version: String, notes: String) =
        sp.edit().putString("installedVersion", version).putString("installedNotes", notes).apply()
    fun installedNotes(version: String): String =
        if (sp.getString("installedVersion", null) == version) sp.getString("installedNotes", null).orEmpty() else ""
}

object Updater {
    enum class Step { IDLE, CHECKING, DOWNLOADING }
    @Volatile var step = Step.IDLE
        private set
    @Volatile var error: UiText? = null
        private set

    /** Bytes of the running download. */
    @Volatile var downloaded = 0L
        private set
    /** The version that was loaded while another app was in front. */
    @Volatile var ready: String? = null
        private set
    /** The update that goes on once the user allowed NewEra to install apps. Main thread only. */
    private var afterPermission: UpdateLogic.Release? = null
    @Volatile private var worker: Thread? = null
    /** Asked by the user. The interrupt that carries it does not last: a blocked read ends with an error and clears it. */
    @Volatile private var cancelled = false

    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun available(ctx: Context): UpdateLogic.Release? =
        UpdatePrefs(ctx).release()?.takeIf { UpdateLogic.isNewer(it.version, BuildConfig.VERSION_NAME) }

    fun banner(ctx: Context): UpdateLogic.Release? {
        val p = UpdatePrefs(ctx)
        return if (p.enabled) available(ctx)?.takeIf { it.version != p.dismissed } else null
    }

    fun dismiss(ctx: Context, version: String) { UpdatePrefs(ctx).dismissed = version }

    fun maybeCheck(ctx: Context) {
        val p = UpdatePrefs(ctx)
        if (UpdateLogic.shouldCheck(p.enabled, p.lastCheck, System.currentTimeMillis())) check(ctx, manual = false)
    }

    private fun begin(next: Step): Boolean = synchronized(this) {
        if (step != Step.IDLE) return false
        step = next
        error = null
        true
    }

    /** [announce]: tell the result with a message and offer the update at once, for pages that don't show it themselves. */
    fun check(ctx: Context, manual: Boolean, announce: Boolean = manual) {
        if (!begin(Step.CHECKING)) return
        val app = ctx.applicationContext
        val p = UpdatePrefs(app)
        if (announce) toast(app, UiText.res(R.string.upd_status_checking))
        Thread({
            try {
                val found = newest { notes -> p.saveInstalledNotes(BuildConfig.VERSION_NAME, notes) }
                // The answer without a description never replaces the same release with one.
                if (found?.tag != p.release()?.tag || found?.notes?.isNotEmpty() == true) p.save(found)
                p.lastCheck = System.currentTimeMillis()
                p.answeredAt = p.lastCheck
                AppLog.i("NewEra updates: ${found?.tag ?: "no matching release"}, installed ${BuildConfig.VERSION_NAME}")
                if (announce) main.post {
                    if (found == null) toast(app, UiText.res(R.string.upd_err_no_release))
                    else if (!UpdateLogic.isNewer(found.version, BuildConfig.VERSION_NAME)) toast(app, UiText.res(R.string.upd_status_latest))
                    else if (ctx is Activity && !ctx.isFinishing && !ctx.isDestroyed) start(ctx)
                }
            } catch (e: Exception) {
                AppLog.e("NewEra updates: check failed", e)
                p.lastCheck = System.currentTimeMillis() - UpdateLogic.CHECK_INTERVAL_MS +
                    (if (offline(e)) UpdateLogic.RETRY_OFFLINE_MS else UpdateLogic.RETRY_MS)
                val text = UiText.res(R.string.upd_err_check, UiText.raw(reason(e)))
                // A check nobody asked for fails quietly: without a network there is nothing to repair here.
                if (manual) error = text
                if (announce) toast(app, text)
            } finally {
                step = Step.IDLE
            }
        }, "desktop-update-check").start()
    }

    /** The newest release with a NewEra APK. If the list is refused or unreadable, its page on github.com names it as well. */
    private fun newest(installedNotes: (String) -> Unit): UpdateLogic.Release? {
        try {
            var rel: UpdateLogic.Release? = null
            // Prereleases count too, so the list is read and not only the latest release.
            ReleaseFeed.pages { page ->
                rel = UpdateLogic.newestInPage(page, rel)
                UpdateLogic.notesOf(page, BuildConfig.VERSION_NAME)?.let(installedNotes)
                rel == null
            }
            return rel
        } catch (e: Exception) {
            val rel = runCatching { ReleaseFeed.latest() }.getOrNull() ?: throw e
            AppLog.i("NewEra updates: the list of releases failed (${e.message}), the latest is ${rel.tag}", ui = false)
            return rel
        }
    }

    internal fun offline(e: Exception) =
        e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException

    internal fun reason(e: Exception): String = when {
        offline(e) -> "no internet connection."
        e is GitHubAnswer -> if (e.status == 403 || e.status == 429) "GitHub gets too many questions from this network. Try again later." else "GitHub answered with error ${e.status}. Try again later."
        e is javax.net.ssl.SSLException -> "the secure connection to GitHub failed. Check the date and the time of the phone."
        e is java.io.IOException && "ENOSPC" in e.toString() -> "there is not enough free storage on the phone."
        e is java.io.IOException -> "the connection was interrupted. Try again."
        else -> e.message ?: e.javaClass.simpleName
    }

    /** Downloads the verified release APK inside the app, then opens the Android installer. */
    fun start(act: Activity) {
        val rel = available(act) ?: return
        Sheet.Builder(act)
            .setTitle(act.getString(R.string.upd_status_available, rel.version))
            .setMessage(act.getString(R.string.upd_open_browser, rel.apkName))
            .setPositiveButton(R.string.upd_download) { _, _ -> if (install(act, rel)) showProgress(act, rel) }
            .setNegativeButton(R.string.act_cancel, null)
            .show()
    }

    private fun showProgress(act: Activity, rel: UpdateLogic.Release) {
        val dialog = Sheet.Builder(act)
            .setTitle(act.getString(R.string.upd_status_available, rel.version))
            .setMessage(act.getString(R.string.upd_downloading, UpdateLogic.megabytes(0)))
            .setCancelable(false)
            .setNegativeButton(R.string.act_cancel) { _, _ -> cancel() }
            .create()
        dialog.show()
        val app = act.applicationContext
        main.post(object : Runnable {
            override fun run() {
                if (!dialog.isShowing) return
                if (step == Step.DOWNLOADING) {
                    dialog.setMessage(act.getString(R.string.upd_downloading, UpdateLogic.megabytes(downloaded)))
                    main.postDelayed(this, 300)
                } else {
                    runCatching { dialog.dismiss() }
                    error?.let { toast(app, it) }
                }
            }
        })
    }

    fun cancel() {
        cancelled = true
        worker?.interrupt()
    }

    /** [step], [downloaded] and [error] tell how it goes on. False if something else is running. */
    fun install(act: Activity, rel: UpdateLogic.Release): Boolean {
        if (step == Step.IDLE && askToInstall(act)) { afterPermission = rel; error = null; return false }
        if (!begin(Step.DOWNLOADING)) return false
        downloaded = 0
        ready = null
        cancelled = false
        val app = act.applicationContext
        worker = Thread({
            try {
                val apk = SelfUpdate.download(app, rel, { cancelled }) { downloaded = it }
                check(!cancelled) { ResumingDownload.CANCELLED }
                AppLog.i("NewEra update ${rel.version} downloaded and verified")
                main.post {
                    if (cancelled) return@post
                    if (!inFront()) {
                        // Android lets nothing open from the background. The file waits: the next tap on Install finds it.
                        ready = rel.version
                        return@post
                    }
                    try {
                        val target = if (!act.isFinishing && !act.isDestroyed) act else app
                        val intent = ComponentPackages.installerIntent(app, apk)
                        if (target !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        target.startActivity(intent)
                    } catch (e: Exception) {
                        AppLog.e("NewEra update: installer unavailable", e)
                        error = UiText.res(R.string.upd_err_download, UiText.raw(reason(e)))
                    }
                }
            } catch (e: Exception) {
                if (cancelled) AppLog.i("NewEra update: download cancelled") // on purpose is not a fault
                else {
                    AppLog.e("NewEra update: download failed", e)
                    error = UiText.res(R.string.upd_err_download, UiText.raw(reason(e)))
                }
            } finally {
                worker = null
                step = Step.IDLE
            }
        }, "newera-update-download").also { it.start() }
        return true
    }

    /**
     * Android's own way asks in the middle of the installation, and there the installation may end without a word.
     * True if its page is open; without such a page the installer has to ask after all.
     */
    private fun askToInstall(act: Activity): Boolean = !act.packageManager.canRequestPackageInstalls() && try {
        act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", act.packageName, null)))
        true
    } catch (e: android.content.ActivityNotFoundException) { false }

    /** The page is in front again. An update that waited for the permission goes on, or says what is missing. */
    fun resumed(act: Activity) {
        val rel = afterPermission ?: return
        afterPermission = null
        if (act.packageManager.canRequestPackageInstalls()) install(act, rel)
        else error = UiText.res(R.string.upd_err_permission)
    }

    private fun inFront(): Boolean {
        val state = android.app.ActivityManager.RunningAppProcessInfo()
        android.app.ActivityManager.getMyMemoryState(state)
        return state.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    private fun toast(ctx: Context, text: UiText) {
        main.post { Toast.makeText(ctx, text.get(ctx), Toast.LENGTH_SHORT).show() }
    }
}

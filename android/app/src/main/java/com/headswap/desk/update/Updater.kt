package com.headswap.desk.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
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
                // /releases/latest omits prereleases. Follow pagination using only the fixed repository host.
                var rel: UpdateLogic.Release? = null
                var installed: String? = null
                ReleaseFeed.pages { page ->
                    rel = UpdateLogic.newestInPage(page, rel)
                    installed = installed ?: UpdateLogic.notesOf(page, BuildConfig.VERSION_NAME)
                }
                val found = rel
                p.save(found)
                installed?.let { p.saveInstalledNotes(BuildConfig.VERSION_NAME, it) }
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
                p.lastCheck = System.currentTimeMillis() - UpdateLogic.CHECK_INTERVAL_MS + UpdateLogic.RETRY_MS
                val text = UiText.res(R.string.upd_err_check, UiText.raw(reason(e)))
                // A check nobody asked for fails quietly: without a network there is nothing to repair here.
                if (manual) error = text
                if (announce) toast(app, text)
            } finally {
                step = Step.IDLE
            }
        }, "desktop-update-check").start()
    }

    private fun reason(e: Exception): String = when (e) {
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException -> "no internet connection."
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
        if (!begin(Step.DOWNLOADING)) return false
        downloaded = 0
        cancelled = false
        val app = act.applicationContext
        worker = Thread({
            try {
                val apk = SelfUpdate.download(app, rel) { downloaded = it }
                check(!cancelled) { "Download cancelled." }
                AppLog.i("NewEra update ${rel.version} downloaded and verified")
                main.post {
                    if (cancelled) return@post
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

    private fun toast(ctx: Context, text: UiText) {
        main.post { Toast.makeText(ctx, text.get(ctx), Toast.LENGTH_SHORT).show() }
    }
}

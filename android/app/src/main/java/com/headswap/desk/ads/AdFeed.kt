package com.headswap.desk.ads

import android.content.Context
import com.headswap.desk.AppLog
import com.headswap.desk.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/**
 * Downloads ads/config.json at most every [REFRESH_MS] and keeps the last good copy. Sends no identifiers:
 * the request is the same plain GET for every user, like the update check.
 */
object AdFeed {
    private const val PREFS = "ads"
    private const val REFRESH_MS = 12L * 60 * 60 * 1000
    private const val MAX_BYTES = 256 * 1024

    @Volatile private var cached: Pair<String, AdConfig?>? = null
    @Volatile private var fetching = false

    /** Empty in builds without ads (BuildConfig.ADS_CONFIG_URL = ""). */
    val enabledInBuild: Boolean get() = BuildConfig.ADS_CONFIG_URL.isNotBlank()

    fun config(ctx: Context): AdConfig? {
        if (!enabledInBuild) return null
        val raw = prefs(ctx).getString("json", null) ?: return null
        cached?.let { if (it.first == raw) return it.second }
        return AdConfig.parse(raw).also { cached = raw to it }
    }

    fun maybeRefresh(ctx: Context) {
        if (!enabledInBuild || fetching) return
        val p = prefs(ctx)
        if (System.currentTimeMillis() - p.getLong("fetchedAt", 0) < REFRESH_MS) return
        fetching = true
        val app = ctx.applicationContext
        Thread({
            try {
                val json = download(BuildConfig.ADS_CONFIG_URL)
                // Keep the last good file if the new one does not parse.
                if (AdConfig.parse(json) != null) prefs(app).edit().putString("json", json).apply()
                prefs(app).edit().putLong("fetchedAt", System.currentTimeMillis()).apply()
            } catch (e: Exception) {
                AppLog.i("ads: config fetch failed: ${e.message}", ui = false)
            } finally {
                fetching = false
            }
        }, "ads-config").apply { isDaemon = true }.start()
    }

    fun context(ctx: Context, carActive: Boolean, homeVisible: Boolean, setupIncomplete: Boolean): AdPolicy.Context {
        val installed = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).firstInstallTime }.getOrDefault(0L)
        return AdPolicy.Context(carActive, homeVisible, setupIncomplete, installed, System.currentTimeMillis(), LocalDate.now().toString())
    }


    fun lastFullscreen(ctx: Context): Long = prefs(ctx).getLong("fullscreenShownAt", 0)
    fun markFullscreen(ctx: Context) = prefs(ctx).edit().putLong("fullscreenShownAt", System.currentTimeMillis()).apply()

    /** Until when "Connect automatically" is unlocked; 0 = never unlocked on this install. */
    fun autoConnectUnlockedUntil(ctx: Context): Long = prefs(ctx).getLong("autoConnectUntil", 0)
    fun unlockAutoConnect(ctx: Context, nowMs: Long = System.currentTimeMillis()) =
        prefs(ctx).edit().putLong("autoConnectUntil", nowMs + AdPolicy.UNLOCK_MS).apply()

    /**
     * Whether a saved "Connect automatically" may act now. Ads off, quiet days or a running unlock all
     * allow it. Someone who had it on before this rule existed gets a first week without asking.
     */
    fun autoConnectAllowed(ctx: Context): Boolean {
        val until = autoConnectUnlockedUntil(ctx)
        if (until == 0L) { unlockAutoConnect(ctx); return true }
        val c = context(ctx, carActive = false, homeVisible = true, setupIncomplete = false)
        return !AdPolicy.autoConnectNeedsUnlock(config(ctx), c, until)
    }

    /** Whole days left on a running unlock, or null when no unlock applies (ads off, quiet days, none yet). */
    fun autoConnectDaysLeft(ctx: Context): Int? {
        val until = autoConnectUnlockedUntil(ctx)
        val now = System.currentTimeMillis()
        if (until <= now || until - now > AdPolicy.UNLOCK_MS) return null
        val cfg = config(ctx) ?: return null
        val c = context(ctx, carActive = false, homeVisible = true, setupIncomplete = false)
        if (!AdPolicy.autoConnectNeedsUnlock(cfg, c, 0)) return null
        return (((until - now) + AdPolicy.DAY_MS - 1) / AdPolicy.DAY_MS).toInt()
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun download(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "NewEra/${BuildConfig.VERSION_NAME}")
        }
        try {
            check(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
            val bytes = conn.inputStream.use { it.readNBytes(MAX_BYTES + 1) }
            check(bytes.size <= MAX_BYTES) { "config too large" }
            return String(bytes, Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }
}

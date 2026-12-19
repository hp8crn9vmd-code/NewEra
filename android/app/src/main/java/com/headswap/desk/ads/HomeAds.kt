package com.headswap.desk.ads

import android.app.Activity
import android.os.Handler
import android.os.Looper
import com.headswap.desk.AppLog
import android.widget.LinearLayout

/**
 * The home page's ads: two slots and a full-screen ad after "Connect automatically" is turned on.
 * Everything goes through [AdPolicy]; a car session, the setup card or the settings page hide it all.
 */
internal class HomeAds(private val activity: Activity) {
    private val hero = AdSlotView(activity, ::label)
    private val bottom = AdSlotView(activity, ::label)
    private val fullscreen = FullscreenAd(activity)
    private val main = Handler(Looper.getMainLooper())

    fun attachHero(parent: LinearLayout) = parent.addView(hero, LinearLayout.LayoutParams(-1, -2))
    fun attachBottom(parent: LinearLayout) = parent.addView(bottom, LinearLayout.LayoutParams(-1, -2))

    /** Call whenever the home page is refreshed. Cheap when nothing changes. */
    fun refresh(carActive: Boolean, homeVisible: Boolean, setupIncomplete: Boolean) {
        AdFeed.maybeRefresh(activity)
        val cfg = AdFeed.config(activity)
        val c = AdFeed.context(activity, carActive, homeVisible, setupIncomplete)
        if (carActive) fullscreen.dismiss()
        val slots = AdPolicy.homeSlots(cfg, c)
        val lang = activity.resources.configuration.locales[0].language
        val base = cfg?.webBaseUrl ?: AdConfig.DEFAULT_BASE_URL
        hero.show(if (AdSlot.HERO in slots) cfg?.unitFor(AdSlot.HERO, c.today) else null, lang, base)
        bottom.show(if (AdSlot.BOTTOM in slots) cfg?.unitFor(AdSlot.BOTTOM, c.today) else null, lang, base)
        hero.tick()
        bottom.tick()
    }

    /**
     * The user just turned on "Connect automatically". Runs a moment later, after the switch has redrawn,
     * and only while no car session is actually running.
     */
    fun onAutoConnectEnabled(carActive: () -> Boolean, setupIncomplete: () -> Boolean) {
        main.postDelayed({
            if (activity.isFinishing || activity.isDestroyed) return@postDelayed
            AdFeed.maybeRefresh(activity)
            val cfg = AdFeed.config(activity)
            if (cfg == null) { AppLog.i("ads: full-screen skipped: no ad settings yet", ui = false); return@postDelayed }
            val c = AdFeed.context(activity, carActive(), homeVisible = true, setupIncomplete = setupIncomplete())
            if (!AdPolicy.fullscreen(cfg, c, AdFeed.lastFullscreen(activity))) {
                AppLog.i("ads: full-screen skipped: car=${c.carActive} setup=${c.setupIncomplete} " +
                    "days=${c.daysSinceInstall}/${cfg.quietDays} enabled=${cfg.enabled}", ui = false)
                return@postDelayed
            }
            val unit = cfg.unitFor(AdSlot.FULLSCREEN, c.today) as? AdUnit.Web ?: return@postDelayed
            fullscreen.show(unit, cfg.webBaseUrl, "Connect automatically is on",
                "CarLife will start as soon as you plug in the cable.") { AdFeed.markFullscreen(activity) }
        }, 350)
    }

    /** A new visit to the home page gets fresh ads instead of the ones loaded last time. */
    fun reset() {
        hero.clear()
        bottom.clear()
    }

    fun destroy() {
        reset()
        fullscreen.dismiss()
    }

    private fun label(unit: AdUnit) = if (unit is AdUnit.Sponsor) "SPONSORED" else "SPONSORED · AD"
}

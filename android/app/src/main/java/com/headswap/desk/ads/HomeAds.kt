package com.headswap.desk.ads

import android.app.Activity
import android.os.Handler
import android.os.Looper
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
     * The user turned on "Connect automatically". If the sponsor screen applies, it is shown first: watching
     * it unlocks the setting for 7 days, closing it leaves the setting off. With no ad to show (ads off,
     * quiet days, nothing loaded, an ad blocker) the setting simply turns on.
     */
    fun requestAutoConnect(carActive: () -> Boolean, setupIncomplete: () -> Boolean, granted: () -> Unit, declined: () -> Unit) {
        AdFeed.maybeRefresh(activity)
        val cfg = AdFeed.config(activity)
        val c = AdFeed.context(activity, carActive(), homeVisible = true, setupIncomplete = setupIncomplete())
        val unit = cfg?.unitFor(AdSlot.FULLSCREEN, c.today) as? AdUnit.Web
        if (cfg == null || unit == null || !AdPolicy.autoConnectNeedsUnlock(cfg, c, AdFeed.autoConnectUnlockedUntil(activity))) {
            // In the car or during setup no ad may be shown: give the week rather than a setting that
            // silently turns itself off again.
            if (c.carActive || c.setupIncomplete) AdFeed.unlockAutoConnect(activity)
            granted()
            return
        }
        val unlock = { AdFeed.unlockAutoConnect(activity); granted() }
        main.postDelayed({
            if (activity.isFinishing || activity.isDestroyed) { declined(); return@postDelayed }
            fullscreen.show(
                unit, cfg.webBaseUrl,
                title = "Unlock Connect automatically",
                subtitle = "A short message from a sponsor turns it on for 7 days. Ads keep NewEra free.",
                primary = "Turn on for 7 days",
                primaryAfterSeconds = 5,
                doneTitle = "Connect automatically is on",
                doneSubtitle = "CarLife will start as soon as you plug in the cable. On for 7 days.",
                onFilled = { AdFeed.markFullscreen(activity) },
                onPrimary = unlock,
                onClose = declined,
                onNoFill = unlock,
            )
        }, 250)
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

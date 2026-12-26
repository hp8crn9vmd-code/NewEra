package com.headswap.desk.dex

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.headswap.desk.reserve.BannerPolicy
import com.headswap.desk.reserve.DriveReserve
import com.headswap.desk.reserve.PhoneAds
import com.headswap.desk.reserve.ReserveOfferPolicy
import com.headswap.desk.reserve.ReserveOfferPolicy.Act
import com.headswap.desk.reserve.ReservePolicy
import com.newera.launcher.ui.Sheet
import com.unity3d.mediation.LevelPlayAdError
import com.unity3d.mediation.LevelPlayAdInfo
import com.unity3d.mediation.LevelPlayAdSize
import com.unity3d.mediation.banner.LevelPlayBannerAdView
import com.unity3d.mediation.banner.LevelPlayBannerAdViewListener

/**
 * The drive time on the home page of the phone, and the banner below it. Both are gone as soon as the car is involved.
 * With no time left the main button of the page takes this over, so nothing is said twice.
 */
internal class ReservePanel(
    private val host: Activity,
    private val ui: DesktopSetupViews,
    home: LinearLayout,
    /** The home page is seen, and nothing is connected or being connected. */
    private val parked: () -> Boolean,
    /** The main button of the page offers this already. */
    private val mainButton: () -> Boolean,
    /** Hours came in after there were none. */
    private val timeAdded: () -> Unit,
) {
    private val card = ui.section(home).apply { visibility = View.GONE }
    private val time: TextView
    private val level: ReserveLevel
    private val detail: TextView
    private val button: Button
    private val slot = FrameLayout(host).apply { visibility = View.GONE; setBackgroundColor(ui.background); setPadding(0, ui.dp(8), 0, 0) }
    private var page: View? = null
    private var active = false
    private var resumedAt = 0L
    private var wasAllowed: Boolean? = null
    private var banner: LevelPlayBannerAdView? = null
    private var bannerAgainAt = 0L
    private var bannerSince = 0L
    private var bannerShown = false

    /** What can be done now. The main button shows it when there is no time left. */
    var offer = look()
        private set

    init {
        val line = LinearLayout(host).apply { gravity = Gravity.CENTER_VERTICAL }
        card.addView(line, LinearLayout.LayoutParams(-1, -2))
        ui.text(line, "Drive time", 16f, true).layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        time = ui.text(line, "", 16f, true).apply { layoutParams = LinearLayout.LayoutParams(-2, -2) }
        level = ReserveLevel(host)
        card.addView(level, LinearLayout.LayoutParams(-1, ui.dp(6)).apply { topMargin = ui.dp(8); bottomMargin = ui.dp(8) })
        detail = ui.text(card, "", 13f)
        button = ui.button(card, "") { act() }
    }

    /** At the bottom of the screen, below [page]: a banner that has to be scrolled to is not seen and does not count. */
    fun attachBanner(page: View) {
        this.page = page
        (page.parent as FrameLayout).addView(slot, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    }

    /** The page ends where the banner begins, so nothing is covered. */
    private fun showBanner(on: Boolean) {
        bannerShown = on
        slot.visibility = if (on) View.VISIBLE else View.GONE
        val page = page ?: return
        val params = page.layoutParams as FrameLayout.LayoutParams
        val room = if (on) ui.dp(BannerPolicy.HEIGHT_DP) + slot.paddingTop else 0
        if (params.bottomMargin != room) { params.bottomMargin = room; page.layoutParams = params }
    }

    fun resume() { active = true; resumedAt = SystemClock.elapsedRealtime(); DriveReserve.forget(host); refresh() }
    fun pause() { active = false; clearBanner() }

    private fun free() = active && !host.isFinishing && !host.isDestroyed && parked() && !DriveReserve.showing &&
        host.display?.displayId == Display.DEFAULT_DISPLAY

    private fun look() = ReserveOfferPolicy.offer(PhoneAds.allowed(host), PhoneAds.video, DriveReserve.left(host), DriveReserve.freeWait(host))

    fun refresh() {
        if (active) PhoneAds.pageInFront(resumedAt)
        val free = free()
        val left = DriveReserve.left(host)
        if (free) PhoneAds.tick(host, ReservePolicy.hasRoom(left))
        offer = look()
        val allowed = DriveReserve.allowed(host)
        if (free) {
            if (wasAllowed == false && allowed) timeAdded()
            wasAllowed = allowed
        }
        show(card, parked() && !mainButton())
        set(time, ReservePolicy.text(left))
        level.show(left.toFloat() / ReservePolicy.MAX)
        set(detail, offer.detail)
        set(button, offer.label)
        show(button, offer.act != Act.FULL)
        val enabled = offer.act != Act.WAIT
        if (button.isEnabled != enabled) button.isEnabled = enabled
        if (free && PhoneAds.allowed(host) && PhoneAds.ready) loadBanner() else clearBanner()
    }

    fun act() {
        if (!free()) return
        offer = look()
        when (offer.act) {
            Act.ALLOW -> askForAds(host) { refresh() }
            Act.WATCH -> Sheet.Builder(host).setTitle("Only while parked")
                .setMessage("Watch the video to its end to add ${ReservePolicy.VIDEO / ReservePolicy.HOUR} hours. It may play sound on the phone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("I'm parked") { _, _ -> if (free()) { clearBanner(); PhoneAds.show(host); refresh() } }.show()
            Act.FREE -> { DriveReserve.addFree(host); refresh() }
            Act.AGAIN -> { PhoneAds.again(); refresh() }
            Act.WAIT, Act.FULL -> Unit
        }
    }

    private fun set(view: TextView, value: String) { if (view.text.toString() != value) view.text = value }
    private fun show(view: View, on: Boolean) { val next = if (on) View.VISIBLE else View.GONE; if (view.visibility != next) view.visibility = next }

    private fun clearBanner() {
        val old = banner ?: return
        banner = null
        showBanner(false)
        slot.removeAllViews()
        old.destroy()
    }

    private fun loadBanner() {
        val now = SystemClock.elapsedRealtime()
        banner?.let { if (BannerPolicy.silent(bannerShown, now - bannerSince)) noBanner(null, "no answer"); return }
        val page = page ?: return
        if (now < bannerAgainAt) return
        if (!BannerPolicy.fits((page.parent as View).width / host.resources.displayMetrics.density)) return noBanner(null, "the screen is too narrow")
        try {
            val view = LevelPlayBannerAdView(host, PhoneAds.BANNER, LevelPlayBannerAdView.Config.Builder().setAdSize(LevelPlayAdSize.BANNER).build())
            banner = view
            bannerSince = now
            view.setBannerListener(object : LevelPlayBannerAdViewListener {
                // The place opens only for an ad that is there: no hole, and no jump for nothing.
                override fun onAdLoaded(adInfo: LevelPlayAdInfo) = host.runOnUiThread {
                    if (banner === view && !bannerShown) { showBanner(true); PhoneAds.bannerReady() }
                }
                override fun onAdDisplayed(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdLoadFailed(error: LevelPlayAdError) = failed(view, error, false)
                override fun onAdDisplayFailed(adInfo: LevelPlayAdInfo, error: LevelPlayAdError) = failed(view, error, true)
                override fun onAdClicked(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdExpanded(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdCollapsed(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdLeftApplication(adInfo: LevelPlayAdInfo) = Unit
            })
            slot.visibility = View.INVISIBLE
            slot.addView(view, FrameLayout.LayoutParams(ui.dp(BannerPolicy.WIDTH_DP), ui.dp(BannerPolicy.HEIGHT_DP), Gravity.CENTER_HORIZONTAL))
            view.loadAd()
        } catch (e: Exception) { noBanner(null, e.toString()) }
    }

    private fun failed(view: LevelPlayBannerAdView, error: LevelPlayAdError, couldNotBeShown: Boolean) = host.runOnUiThread {
        if (banner === view && !BannerPolicy.stays(bannerShown, couldNotBeShown)) noBanner(error.getErrorCode(), error.getErrorMessage())
    }

    private fun noBanner(code: Int?, message: String) {
        bannerAgainAt = SystemClock.elapsedRealtime() + BannerPolicy.AGAIN_MS
        PhoneAds.bannerFailed(code, message)
        clearBanner()
    }

    /** One bar per video. */
    private class ReserveLevel(host: Activity) : View(host) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var part = 0f
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        fun show(value: Float) { if (kotlin.math.abs(value - part) > 0.001f) { part = value; invalidate() } }
        override fun onDraw(canvas: Canvas) {
            val count = (ReservePolicy.MAX / ReservePolicy.VIDEO).toInt()
            val gap = height * 0.75f
            val width = (width - gap * (count - 1)) / count
            val round = height / 2f
            for (i in 0 until count) {
                val x = i * (width + gap)
                paint.color = NewEraPalette.surfaceRaised
                canvas.drawRoundRect(x, 0f, x + width, height.toFloat(), round, round, paint)
                val filled = (part * count - i).coerceIn(0f, 1f) * width
                if (filled <= 0f) continue
                paint.color = NewEraPalette.accent
                canvas.drawRoundRect(x, 0f, x + maxOf(filled, height.toFloat()), height.toFloat(), round, round, paint)
            }
        }
    }

    companion object {
        private const val POLICY = "https://unity.com/legal/privacy-policy"

        fun askForAds(host: Activity, answered: () -> Unit) {
            Sheet.Builder(host).setTitle("Ads on this phone")
                .setMessage("Videos add drive time, and a small banner appears at the bottom of the home page. Neither is ever shown in the car.\n\n$WHAT_IS_SENT\n\n" +
                    "Without ads no hours are added. You can turn them off at any time under Settings, Drive time. The hours you have stay.")
                .setPositiveButton("Allow ads") { _, _ -> PhoneAds.allow(host, true); answered() }
                .setNegativeButton("Not now", null)
                .setNeutralButton("Privacy policy") { _, _ -> openPolicy(host) }.show()
        }

        const val WHAT_IS_SENT = "The ads come from Unity LevelPlay and its partners. They receive technical data such as the model of the phone, its advertising ID " +
            "and its network address. NewEra tells them not to use your interests."

        fun openPolicy(host: Activity) {
            runCatching { host.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(POLICY))) }
        }
    }
}

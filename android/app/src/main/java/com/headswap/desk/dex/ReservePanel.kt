package com.headswap.desk.dex

import android.app.Activity
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.headswap.desk.R
import com.headswap.desk.reserve.Adsterra
import com.headswap.desk.reserve.BannerPolicy
import com.headswap.desk.reserve.DriveReserve
import com.headswap.desk.reserve.PhoneAds
import com.headswap.desk.reserve.ReserveOfferPolicy
import com.headswap.desk.reserve.ReserveOfferPolicy.Act
import com.headswap.desk.reserve.ReservePolicy
import com.headswap.desk.reserve.TripAd
import com.headswap.desk.reserve.TripAdPolicy
import com.headswap.desk.reserve.WebBanner
import com.headswap.desk.ui.InterfaceDesign
import com.newera.launcher.ui.Sheet
import com.unity3d.mediation.LevelPlayAdError
import com.unity3d.mediation.LevelPlayAdInfo
import com.unity3d.mediation.LevelPlayAdSize
import com.unity3d.mediation.banner.LevelPlayBannerAdView
import com.unity3d.mediation.banner.LevelPlayBannerAdViewListener

/**
 * The Drive Reserve at the head of the home page: the name of NewEra, the dial, and below it what can be added. The dial
 * stays during a trip, the button is gone as soon as the car is involved. The banner stands at the bottom of the screen.
 */
internal class ReservePanel(
    private val host: Activity,
    private val ui: DesktopSetupViews,
    home: LinearLayout,
    /** The home page is seen, and nothing is connected or being connected. */
    private val parked: () -> Boolean,
    /** The car is involved, whatever page is open. */
    private val connected: () -> Boolean,
    /** Hours came in after there were none. */
    private val timeAdded: () -> Unit,
    /** The page with the rules. */
    explain: () -> Unit,
) {
    private val place = ui.column().apply { visibility = View.GONE }
    private val button: Button
    private val detail: TextView
    private var shown: ReserveOfferPolicy.Offer? = null
    /** The head of the card, with room for the controls of the page. */
    val head: LinearLayout
    private val slot = FrameLayout(host).apply { visibility = View.GONE; setPadding(0, ui.dp(8), 0, 0) }
    private var page: View? = null
    private var active = false
    private var resumedAt = 0L
    private var touchedAt = 0L
    private var wasAllowed: Boolean? = null
    private var banner: LevelPlayBannerAdView? = null
    private var bannerAgainAt = 0L
    private var bannerSince = 0L
    /** An ad came for this [banner]. */
    private var bannerLoaded = false
    private var bannerShown = false
    private var bannerFailures = 0
    /** The banner of Adsterra, while the service has none. One of the two is on the page, never both. */
    private var spare: WebBanner? = null
    private var spareLoaded = false
    private var spareAgainAt = 0L
    /** Whoever closes the question without an answer is not asked again before the page is opened anew. */
    private var asked = false
    private var askedFull = false
    private val dropLater = Runnable { dropSpare(); dropBanner() }

    /** What can be done now. The main button shows it when there is no time left. */
    var offer = look()
        private set

    init {
        val card = ui.section(home)
        head = ui.wordmark(card)
        val gauge = ReserveGauge(host, { DriveReserve.left(host) }) { DriveReserve.allowed(host) }
        gauge.tooltipText = "How it works"
        gauge.setOnClickListener { explain() }
        card.addView(gauge, LinearLayout.LayoutParams(-1, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = ui.dp(8) })
        card.addView(place, LinearLayout.LayoutParams(-1, -2))
        button = ui.button(place, "", DesktopSetupViews.Emphasis.PRIMARY) { act() }
        detail = ui.text(place, "", 13f).apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, ui.dp(8), 0, 0) }
    }

    /** At the bottom of the screen, below [page]: a banner that has to be scrolled to is not seen and does not count. */
    fun attachBanner(page: View) {
        this.page = page
        (page.parent as FrameLayout).addView(slot, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    }

    /** The page ends where the banner begins, so nothing is covered. */
    private fun showBanner(free: Boolean) {
        val own = free && bannerLoaded
        banner?.let {
            if (bannerShown != own) if (own) it.resumeAutoRefresh() else it.pauseAutoRefresh()
            it.visibility = if (own) View.VISIBLE else View.INVISIBLE
        }
        bannerShown = own
        val other = free && !own && spareLoaded
        spare?.show(other)
        val on = own || other
        slot.visibility = if (on) View.VISIBLE else if (banner != null || spare != null) View.INVISIBLE else View.GONE
        val page = page ?: return
        val params = page.layoutParams as FrameLayout.LayoutParams
        val room = if (on) ui.dp(BannerPolicy.HEIGHT_DP) + slot.paddingTop else 0
        if (params.bottomMargin != room) { params.bottomMargin = room; page.layoutParams = params }
    }

    fun resume() { slot.removeCallbacks(dropLater); active = true; resumedAt = SystemClock.elapsedRealtime(); DriveReserve.forget(host); refresh() }
    /** The ad stays for a quick return: a new one costs the service another search, and often there is none. */
    fun pause() { active = false; showBanner(false); slot.postDelayed(dropLater, BannerPolicy.KEEP_MS) }
    fun close() { slot.removeCallbacks(dropLater); dropSpare(); dropBanner() }

    private fun free() = active && !host.isFinishing && !host.isDestroyed && parked() && !DriveReserve.showing &&
        host.display?.displayId == Display.DEFAULT_DISPLAY

    private fun look(): ReserveOfferPolicy.Offer = ReserveOfferPolicy.offer(PhoneAds.allowed(host), PhoneAds.video, DriveReserve.left(host),
        DriveReserve.owed(host), DriveReserve.advanceWait(host))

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
        show(place, parked())
        if (shown != offer) { shown = offer; say(offer) }
        when {
            connected() || !PhoneAds.allowed(host) -> { dropSpare(); dropBanner() }
            free -> {
                if (PhoneAds.ready) loadBanner() else showBanner(true)
                if (BannerPolicy.spare(PhoneAds.ready, PhoneAds.banner, PhoneAds.video)) loadSpare()
                afterDrive()
            }
            else -> showBanner(false)
        }
    }

    fun touched() { touchedAt = SystemClock.elapsedRealtime() }

    /** The page is in front with nothing over it, and nobody is about to tap something. */
    private fun calm() = free() && host.hasWindowFocus() && TripAdPolicy.calm(resumedAt, touchedAt, SystemClock.elapsedRealtime())

    private fun afterDrive() {
        if (TripAd.wanted(host) == null) { if (!askedFull && calm() && TripAd.due(host)) askAboutFull() }
        else if (PhoneAds.ready) TripAd.tick(host, ::calm) { showBanner(false) }
    }

    /** Once, and only for whoever allowed ads before there was this kind. */
    private fun askAboutFull() {
        askedFull = true
        Sheet.Builder(host).setTitle("One ad after a drive?")
            .setMessage("After a drive, when you open NewEra on the phone, an ad may fill the phone's screen: at most once a day, and never while the phone is connected to the car. " +
                "It helps to keep NewEra free.\n\nYou can change this under Settings, Drive Reserve.")
            .setPositiveButton("Allow") { _, _ -> TripAd.want(host, true) }
            .setNegativeButton("Not now") { _, _ -> TripAd.want(host, false) }.show()
    }

    fun act() {
        if (!free()) return
        offer = look()
        when (offer.act) {
            Act.ALLOW -> askForAds(host) { refresh() }
            Act.WATCH -> Sheet.Builder(host).setTitle("Only while parked")
                .setMessage("Watch the video to its end to add ${offer.adds / ReservePolicy.HOUR} hours. It may play sound on the phone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("I'm parked") { _, _ -> if (free()) { showBanner(false); PhoneAds.show(host); refresh() } }.show()
            Act.ADVANCE -> { DriveReserve.takeAdvance(host); refresh() }
            Act.AGAIN -> { PhoneAds.again(); refresh() }
            Act.WAIT, Act.FULL -> Unit
        }
    }

    private fun say(offer: ReserveOfferPolicy.Offer) {
        // Platinum is what adds hours now. Anything else is quiet.
        val adds = offer.act == Act.ALLOW || offer.act == Act.WATCH || offer.act == Act.ADVANCE
        with(ui) { button.setEmphasis(if (adds) DesktopSetupViews.Emphasis.PRIMARY else DesktopSetupViews.Emphasis.SECONDARY, InterfaceDesign.PLATINUM) }
        button.text = if (adds) ui.signed(offer.label, R.drawable.ic_bolt, button.currentTextColor, 20) else offer.label
        button.contentDescription = offer.label
        button.isEnabled = offer.act != Act.WAIT
        show(button, offer.act != Act.FULL)
        val plain = offer.act == Act.FULL || offer.act == Act.ALLOW || offer.act == Act.WATCH
        detail.text = if (plain) ui.signed(offer.detail, R.drawable.ic_shield, detail.currentTextColor, 16) else offer.detail
        detail.contentDescription = offer.detail
    }

    private fun show(view: View, on: Boolean) { val next = if (on) View.VISIBLE else View.GONE; if (view.visibility != next) view.visibility = next }

    private fun dropBanner() {
        val old = banner ?: return
        banner = null
        bannerLoaded = false
        slot.removeView(old)
        showBanner(free())
        old.destroy()
        PhoneAds.bannerGone()
    }

    private fun dropSpare() {
        val old = spare ?: return
        spare = null
        spareLoaded = false
        PhoneAds.spare = false
        slot.removeView(old)
        showBanner(free())
        old.close()
    }

    private fun loadSpare() {
        val now = SystemClock.elapsedRealtime()
        if (spare != null || now < spareAgainAt || !Adsterra.offered()) return
        when (PhoneAds.adsterra(host)) { null -> return askAboutAdsterra(); false -> return; true -> Unit }
        val page = page ?: return
        if (!BannerPolicy.fits((page.parent as View).width / host.resources.displayMetrics.density)) return
        spareAgainAt = now + BannerPolicy.SPARE_MS
        try {
            lateinit var view: WebBanner
            view = WebBanner(host, Adsterra.page, PhoneAds.personal(host), { free() }) { came ->
                if (spare === view) {
                    PhoneAds.spareSaid(if (came) "ready" else "none")
                    spareLoaded = came
                    PhoneAds.spare = came
                    if (came) showBanner(free()) else dropSpare()
                }
            }
            spare = view
            view.visibility = View.INVISIBLE
            slot.addView(view, FrameLayout.LayoutParams(ui.dp(BannerPolicy.WIDTH_DP), ui.dp(BannerPolicy.HEIGHT_DP), Gravity.CENTER_HORIZONTAL))
            showBanner(free())
            PhoneAds.spareSaid("asked")
        } catch (e: Exception) { PhoneAds.spareSaid("no web page here"); dropSpare() } // Android's WebView can be missing or turned off.
    }

    /** Once, and only for whoever allowed ads when Adsterra was not among the networks. */
    private fun askAboutAdsterra() {
        if (asked || PhonePairingService.active) return
        asked = true
        Sheet.Builder(host).setTitle("One more ad network")
            .setMessage("When the other networks have no banner, one from Adsterra can take its place at the bottom of the home page. It is never shown in the car.\n\n" +
                "Adsterra then receives the phone's network address and the kind of phone and browser. You can change this under Settings, Drive Reserve.")
            .setPositiveButton("Allow") { _, _ -> PhoneAds.adsterra(host, true) }
            .setNegativeButton("Not now") { _, _ -> PhoneAds.adsterra(host, false) }
            .setNeutralButton("Privacy policy") { _, _ -> open(host, Adsterra.PRIVACY) }.show()
    }

    private fun loadBanner() {
        val now = SystemClock.elapsedRealtime()
        banner?.let {
            showBanner(true)
            if (BannerPolicy.silent(bannerLoaded, now - bannerSince)) noBanner(null, "no answer")
            return
        }
        showBanner(true)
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
                    if (banner === view && !bannerLoaded) {
                        bannerLoaded = true
                        bannerFailures = 0
                        PhoneAds.bannerReady(adInfo.adNetwork)
                        dropSpare()
                        if (free()) showBanner(true) else view.pauseAutoRefresh()
                    }
                }
                override fun onAdDisplayed(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdLoadFailed(error: LevelPlayAdError) = failed(view, error, false)
                override fun onAdDisplayFailed(adInfo: LevelPlayAdInfo, error: LevelPlayAdError) = failed(view, error, true)
                override fun onAdClicked(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdExpanded(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdCollapsed(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdLeftApplication(adInfo: LevelPlayAdInfo) = Unit
            })
            view.visibility = View.INVISIBLE
            slot.addView(view, FrameLayout.LayoutParams(ui.dp(BannerPolicy.WIDTH_DP), ui.dp(BannerPolicy.HEIGHT_DP), Gravity.CENTER_HORIZONTAL))
            showBanner(true)
            view.loadAd()
            PhoneAds.bannerAsked()
        } catch (e: Exception) { noBanner(null, e.toString()) }
    }

    private fun failed(view: LevelPlayBannerAdView, error: LevelPlayAdError, couldNotBeShown: Boolean) = host.runOnUiThread {
        if (banner === view && !BannerPolicy.stays(bannerLoaded, couldNotBeShown)) noBanner(error.getErrorCode(), error.getErrorMessage())
    }

    private fun noBanner(code: Int?, message: String) {
        bannerAgainAt = SystemClock.elapsedRealtime() + BannerPolicy.again(++bannerFailures)
        PhoneAds.bannerFailed(host, code, message)
        dropBanner()
    }

    companion object {
        private const val UNITY = "https://unity.com/legal/privacy-policy"
        private const val INMOBI = "https://www.inmobi.com/privacy-policy"

        fun askForAds(host: Activity, answered: () -> Unit) {
            Sheet.Builder(host).setTitle("Ads on this phone")
                .setMessage("Videos recharge the Drive Reserve, and a small banner appears at the bottom of the home page. After a drive an ad may fill the phone's screen, at most once a day. " +
                    "None of them is ever shown in the car.\n\n$WHAT_IS_SENT\n\n" +
                    "Without ads no hours are added. You can turn them off at any time under Settings, Drive Reserve. The hours you have stay.")
                .setPositiveButton("Allow ads") { _, _ -> PhoneAds.allow(host, true); PhoneAds.adsterra(host, true); TripAd.want(host, true); answered(); askForPersonalAds(host, answered) }
                .setNegativeButton("Not now", null)
                .setNeutralButton("Privacy policies") { _, _ -> choosePolicy(host) }.show()
        }

        const val WHAT_IS_SENT = "The ads come from Unity LevelPlay and its networks ironSource, Unity Ads and InMobi, and some banners from Adsterra. They receive technical data such as the model of the phone, its advertising ID " +
            "and its network address."

        fun whatIsSent(personal: Boolean) = "$WHAT_IS_SENT " + if (personal) "You allowed them to use your interests for the choice of ads."
            else "NewEra tells them not to use your interests."

        /** Its own question: ads come without it too, only less often. */
        private fun askForPersonalAds(host: Activity, answered: () -> Unit) {
            Sheet.Builder(host).setTitle("Personal ads?")
                .setMessage("With them the networks choose ads by your interests, for which they use the phone's advertising ID. More networks answer, so a video or a banner comes more often.\n\n" +
                    "You can change this at any time under Settings, Drive Reserve.")
                .setPositiveButton("Allow") { _, _ -> PhoneAds.personal(host, true); answered() }
                .setNegativeButton("General ads only", null).show()
        }

        fun choosePolicy(host: Activity) {
            Sheet.Builder(host).setTitle("Privacy policies").setMessage("ironSource and Unity Ads belong to Unity.")
                .setPositiveButton("Unity") { _, _ -> open(host, UNITY) }.setNegativeButton("InMobi") { _, _ -> open(host, INMOBI) }
                .setNeutralButton("Adsterra") { _, _ -> open(host, Adsterra.PRIVACY) }.show()
        }

        private fun open(host: Activity, page: String) {
            runCatching { host.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(page))) }
        }
    }
}

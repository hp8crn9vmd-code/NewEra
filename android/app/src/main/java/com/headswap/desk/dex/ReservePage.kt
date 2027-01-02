package com.headswap.desk.dex

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.LinearLayout
import com.google.android.gms.ads.identifier.AdvertisingIdClient
import com.headswap.desk.R
import com.headswap.desk.reserve.DriveReserve
import com.headswap.desk.reserve.PhoneAds
import com.headswap.desk.reserve.ReserveOfferPolicy
import com.headswap.desk.reserve.ReservePolicy
import com.headswap.desk.reserve.TripAd
import com.newera.launcher.ui.Sheet

/** The rules of the Drive Reserve, and the ads that pay for it. */
internal class ReservePage(private val activity: Activity, private val ui: DesktopSetupViews, page: LinearLayout, private val changed: () -> Unit) {
    private val status = ui.status(ui.section(page))
    private val ads: DesktopSetupViews.Toggle
    private val card: DesktopSetupViews.Card
    private val personal: DesktopSetupViews.Toggle
    private val adsterra: DesktopSetupViews.Toggle
    private val trip: DesktopSetupViews.Toggle
    private val why: DesktopSetupViews.Row
    private var shown = PhoneAds.allowed(activity)
    private var shownPersonal = PhoneAds.personal(activity)
    private var shownAdsterra = PhoneAds.adsterra(activity) == true
    private var shownTrip = TripAd.wanted(activity) == true

    init {
        val hour = ReservePolicy.HOUR
        val rules = ui.card(page, "How it works").rows
        ui.note(rules, "You begin with ${ReservePolicy.START / hour} hours", "Once, and they run from the first trip on.")
        ui.note(rules, "A video adds ${ReservePolicy.VIDEO / hour} hours", "Up to ${ReservePolicy.MAX / hour} hours in all. The time runs on whether or not you drive.")
        ui.note(rules, "A trip is never cut off", "A connection that has begun stays. After a stop of less than an hour it starts again, and for ${ReservePolicy.GRACE / hour} hours even with no time left.")
        ui.note(rules, "No internet or no video?", "With less than ${ReservePolicy.LOW / hour} hours left you can take ${ReservePolicy.ADVANCE / hour} hours in advance. The next video adds that much less. Until then there are no more for ${ReservePolicy.ADVANCE_EVERY / hour} hours.")
        ui.note(rules, "The count belongs to this phone", "It goes on when NewEra is removed and installed again. One line of numbers in Android's settings keeps it, and it is never sent.")
        card = ui.card(page, "Ads")
        ads = ui.toggle(card.rows, "Ads on this phone", shown, "On the phone only, never in the car", R.drawable.ic_video) { on ->
            if (on != PhoneAds.allowed(activity)) { PhoneAds.allow(activity, on); shown = on; changed() }
        }
        personal = ui.toggle(card.rows, "Personal ads", shownPersonal, "More networks answer, so an ad comes more often", R.drawable.ic_bolt) { on ->
            if (on != PhoneAds.personal(activity)) { PhoneAds.personal(activity, on); shownPersonal = on; changed() }
        }
        adsterra = ui.toggle(card.rows, "Banner from Adsterra", shownAdsterra, "When the other networks have none", R.drawable.ic_screen) { on ->
            if (on != (PhoneAds.adsterra(activity) == true)) { PhoneAds.adsterra(activity, on); shownAdsterra = on; changed() }
        }
        trip = ui.toggle(card.rows, "Ad after a drive", shownTrip, "Fills the phone's screen, at most once a day", R.drawable.ic_car) { on ->
            if (on != (TripAd.wanted(activity) == true)) { TripAd.want(activity, on); shownTrip = on; changed() }
        }
        why = ui.navigation(card.rows, "Why is there no ad?", "", R.drawable.ic_info) { explain() }
        ui.navigation(card.rows, "Privacy", "What the ad service receives", R.drawable.ic_shield) {
            Sheet.Builder(activity).setTitle("Privacy").setMessage(ReservePanel.whatIsSent(PhoneAds.personal(activity)))
                .setPositiveButton("Privacy policies") { _, _ -> ReservePanel.choosePolicy(activity) }.setNegativeButton("Close", null).show()
        }
    }

    private fun explain() {
        Sheet.Builder(activity).setTitle("Why is there no ad?")
            .setMessage(ReserveOfferPolicy.why(PhoneAds.video, PhoneAds.bannerSeen, PhoneAds.personal(activity)))
            .setPositiveButton("Close", null)
            .setNeutralButton("Test the networks") { _, _ -> test() }.show()
    }

    /**
     * For the person who runs the ads. Networks give an app that is in no store few real ads. Test ads come on a phone that
     * LevelPlay knows by its advertising ID, so that ID can be copied here. It is read on this tap only and kept nowhere.
     */
    private fun test() {
        kotlin.concurrent.thread(name = "newera-ads-id") {
            val id = runCatching { AdvertisingIdClient.getAdvertisingIdInfo(activity.applicationContext).id }.getOrNull()?.takeIf { it.any { sign -> sign != '0' && sign != '-' } }
            activity.runOnUiThread { if (!activity.isFinishing && !activity.isDestroyed) test(id) }
        }
    }

    private fun test(id: String?) {
        val sheet = Sheet.Builder(activity).setTitle("Test the networks")
            .setMessage("This is for the person who runs the ads of NewEra. The test page lists every network and asks it for an ad.\n\n" +
                "Test ads come only on a phone that is entered in LevelPlay under Test devices with its advertising ID" +
                if (id == null) ". This phone has none: turn it on in Android's settings under Google, Ads." else ":\n$id")
            .setPositiveButton("Open the test page") { _, _ -> openTestPage() }.setNegativeButton("Close", null)
        if (id != null) sheet.setNeutralButton("Copy the ID") { _, _ ->
            activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Advertising ID", id))
        }
        sheet.show()
    }

    /** Which networks this app has, and an ad from each. */
    private fun openTestPage() {
        val message = when (PhoneAds.openTestPage(activity)) {
            PhoneAds.TestPage.OPENED -> return
            PhoneAds.TestPage.NEXT_START -> "The test page is ready after the next start: swipe NewEra out of the list of recent apps, open it, wait a moment on the home page, and tap here again."
            PhoneAds.TestPage.NOT_YET -> "The ad service is still starting. Open the home page for a moment, then tap here again."
        }
        Sheet.Builder(activity).setTitle("Test the networks").setMessage(message).setPositiveButton("OK", null).show()
    }

    /** Returns the short form for the list of settings. */
    fun render(): String {
        val left = DriveReserve.left(activity)
        val text = if (left > 0) "${ReservePolicy.text(left)} left" else "No time left"
        status.show(R.drawable.ic_clock, if (left > 0) DesktopSetupViews.Tone.PROGRESS else DesktopSetupViews.Tone.WARNING, text,
            DriveReserve.owed(activity).let { if (it > 0) "${ReservePolicy.text(it)} in advance come off your next videos." else "Recharge it on the home page." })
        val allowed = PhoneAds.allowed(activity)
        if (shown != allowed) { shown = allowed; ads.control.isChecked = allowed }
        val own = PhoneAds.personal(activity)
        if (shownPersonal != own) { shownPersonal = own; personal.control.isChecked = own }
        val third = PhoneAds.adsterra(activity) == true
        if (shownAdsterra != third) { shownAdsterra = third; adsterra.control.isChecked = third }
        val after = TripAd.wanted(activity) == true
        if (shownTrip != after) { shownTrip = after; trip.control.isChecked = after }
        personal.visible(allowed)
        adsterra.visible(allowed)
        trip.visible(allowed)
        why.visible(allowed)
        card.footer(if (allowed) ReserveOfferPolicy.state(PhoneAds.video, PhoneAds.bannerSeen) else "")
        return text
    }
}

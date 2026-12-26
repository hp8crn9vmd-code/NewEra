package com.headswap.desk.dex

import android.app.Activity
import android.widget.LinearLayout
import com.headswap.desk.R
import com.headswap.desk.reserve.DriveReserve
import com.headswap.desk.reserve.PhoneAds
import com.headswap.desk.reserve.ReservePolicy
import com.newera.launcher.ui.Sheet

/** The rules of the drive time, and the ads that pay for it. */
internal class ReservePage(private val activity: Activity, private val ui: DesktopSetupViews, page: LinearLayout, private val changed: () -> Unit) {
    private val status = ui.status(ui.section(page))
    private val ads: DesktopSetupViews.Toggle
    private val card: DesktopSetupViews.Card
    private var shown = PhoneAds.allowed(activity)

    init {
        val hour = ReservePolicy.HOUR
        val rules = ui.card(page, "How it works").rows
        ui.note(rules, "You begin with ${ReservePolicy.START / hour} hours", "Once, and they run from the first trip on.")
        ui.note(rules, "A video adds ${ReservePolicy.VIDEO / hour} hours", "Up to ${ReservePolicy.MAX / hour} hours in all. The time runs on whether or not you drive.")
        ui.note(rules, "A trip is never cut off", "A connection that has begun stays. After a stop of less than an hour it starts again, and for ${ReservePolicy.GRACE / hour} hours even with no time left.")
        ui.note(rules, "No internet or no video?", "With less than ${ReservePolicy.LOW / hour} hours left you can take ${ReservePolicy.ADVANCE / hour} hours in advance. The next video adds that much less. Until then there are no more for ${ReservePolicy.ADVANCE_EVERY / hour} hours.")
        ui.note(rules, "The count belongs to this phone", "It goes on when NewEra is removed and installed again. One line of numbers in Android's settings keeps it, and it is never sent.")
        card = ui.card(page, "Ads")
        ads = ui.toggle(card.rows, "Ads on this phone", shown, "Videos and a small banner. Never in the car", R.drawable.ic_video) { on ->
            if (on != PhoneAds.allowed(activity)) { PhoneAds.allow(activity, on); shown = on; changed() }
        }
        ui.navigation(card.rows, "Privacy", "What the ad service receives", R.drawable.ic_shield) {
            Sheet.Builder(activity).setTitle("Privacy").setMessage(ReservePanel.WHAT_IS_SENT)
                .setPositiveButton("Privacy policy") { _, _ -> ReservePanel.openPolicy(activity) }.setNegativeButton("Close", null).show()
        }
    }

    /** Returns the short form for the list of settings. */
    fun render(): String {
        val left = DriveReserve.left(activity)
        val text = if (left > 0) "${ReservePolicy.text(left)} left" else "No time left"
        status.show(R.drawable.ic_clock, if (left > 0) DesktopSetupViews.Tone.PROGRESS else DesktopSetupViews.Tone.WARNING, text,
            DriveReserve.owed(activity).let { if (it > 0) "${ReservePolicy.text(it)} in advance come off your next videos." else "Add more on the home page." })
        val allowed = PhoneAds.allowed(activity)
        if (shown != allowed) { shown = allowed; ads.control.isChecked = allowed }
        val answers = listOfNotNull(PhoneAds.trouble, PhoneAds.bannerTrouble).takeIf { allowed }.orEmpty()
        card.footer(if (answers.isEmpty()) "" else "Last answer of the ad service: ${answers.joinToString("\n")}")
        return text
    }
}

package com.headswap.desk.dex

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import com.headswap.desk.R
import com.newera.launcher.ui.Sheet

/** The help page: a check that finds what is wrong and leads to it, answers to the usual questions, and the log. */
internal class HelpPage(
    private val context: Context,
    private val ui: DesktopSetupViews,
    private val page: LinearLayout,
    private val fix: (HealthCheckPolicy.Item) -> Unit,
    private val open: (String) -> Unit,
    setup: () -> Unit,
    private val sendLog: () -> Unit,
) {
    private val status: DesktopSetupViews.Status
    private val found: DesktopSetupViews.Card
    private var shown: List<HealthCheckPolicy.Finding>? = null

    init {
        status = ui.status(ui.section(page))
        found = ui.card(page)
        val questions = ui.card(page, "Common questions").rows
        for (answer in HelpAnswers.all) if (answer.page != HelpAnswers.DRIVE_TIME || com.headswap.desk.reserve.DriveReserve.counted) ui.navigation(questions, answer.question) { show(answer) }
        val tools = ui.card(page, "Still not solved?").rows
        ui.action(tools, "Send log", "Shares what happened with the person who helps you") { sendLog() }
        ui.navigation(tools, "Run setup again", "Car screen and activation") { setup() }
    }

    /** Checks again only while the page is read, and once before, so that it never opens empty. */
    fun render(check: () -> List<HealthCheckPolicy.Finding>) {
        if (shown == null || page.visibility == View.VISIBLE) show(check())
    }

    private fun show(findings: List<HealthCheckPolicy.Finding>) {
        if (findings == shown) return
        shown = findings
        val fault = findings.any { it.item.fault }
        status.show(if (fault) R.drawable.ic_alert else R.drawable.ic_check,
            if (fault) DesktopSetupViews.Tone.WARNING else DesktopSetupViews.Tone.SUCCESS,
            HealthCheckPolicy.title(findings), HealthCheckPolicy.detail(findings))
        found.rows.removeAllViews()
        for (finding in findings) ui.notice(found.rows, if (finding.item.fault) R.drawable.ic_alert else R.drawable.ic_info,
            if (finding.item.fault) DesktopSetupViews.Tone.WARNING else DesktopSetupViews.Tone.PROGRESS, null) { fix(finding.item) }.apply {
            title(finding.title)
            summary(finding.detail)
        }
        found.visible(findings.isNotEmpty())
    }

    private fun show(answer: HelpAnswers.Answer) {
        val sheet = Sheet.Builder(context).setTitle(answer.question).setMessage(answer.text)
        if (answer.page == HelpAnswers.LOG) sheet.setPositiveButton("Send log") { _, _ -> sendLog() }
        else sheet.setPositiveButton("Open ${answer.pageTitle}") { _, _ -> open(answer.page) }
        sheet.setNegativeButton("Close", null).show()
    }
}

internal object HelpAnswers {
    const val LOG = "log"
    const val DRIVE_TIME = "reserve"

    /** [page]: the settings page that solves it. */
    data class Answer(val question: String, val text: String, val page: String, val pageTitle: String = "")

    val all = listOf(
        Answer("Nothing appears on the car screen",
            "1. Use the car's USB port for phone projection and a cable that carries data.\n2. Unlock the phone and answer its question about USB.\n" +
                "3. Open CarLife or CarLink on the car screen.\n4. Tap Disconnect in NewEra, then Connect.", "connection", "Connection"),
        Answer("The car screen goes dark or waits when the phone is locked",
            "NewEra keeps the car screen on, also when the phone is locked. The page Phone screen says how your phone does it.\n\n" +
                "• The picture goes dark together with the phone: choose “${PhoneIdleMode.CURTAIN.label}” there.\n" +
                "• With a PIN the apps wait, and the car shows a clock: “Apps go on when locked” leads to the one switch of Android that changes it.",
            "phone-display", "Phone screen"),
        Answer("An app doesn't open or stays black",
            "Films and banking apps often protect their picture. Android then shows it only on the phone, and NewEra can't change that.\n\n" +
                "If another app doesn't open, try it once in the car and send the log. It holds the name of the app and the reason.", LOG),
        Answer("There is no sound in the car",
            "Turn on “Play in the car” and activate NewEra once more: sound starts with the activation. Then turn up the volume of the car and of the phone.\n\n" +
                "Calls take another way: see “Calls are not heard in the car”.", "audio", "Sound"),
        Answer("Calls are not heard in the car",
            "The cable carries the picture and the sound of your apps. The voice of a call reaches the car over Bluetooth only.\n\n" +
                "1. Tap “Calls in the car” on the home page. NewEra says there what is missing and does it with one tap.\n" +
                "2. If NewEra takes another device for your car, choose the right one under “Car for calls”. Leave “Phone calls” switched on for it in Android's Bluetooth settings.\n" +
                "3. If a call is still heard on the phone, choose the car as its sound output in your phone app.\n" +
                "4. If the other side does not hear you, set “Tell the head unit about calls” to Always. Some head units open their microphone only after that.\n\n" +
                "Once paired, NewEra connects the car by itself whenever its screen is used.", "calls", "Calls and Bluetooth"),
        Answer("How do I arrange my apps?",
            "Hold an app in the list of apps and carry it to its place. NewEra Launcher has nine places, Android Desktop has six. Hold it there to carry it on, or to take it off.",
            "car-screen", "Car screen"),
        Answer("What can I say to the microphone?",
            "• Tap a text field on the car screen and speak: NewEra listens instead of opening the keyboard. The keyboard is one more tap away, and “Speak instead of typing” turns this off.\n" +
                "• With an app open, your words go into its search or its message. Say “Send” or tap it to send a message.\n" +
                "• “Open WhatsApp”, “Open YouTube and play Fairuz”, “Play Fairuz”, “Take me to the airport”.\n• “Call Ahmed” finds Ahmed in your phone app. You tap to call.\n• “Home screen”, “Back”, “Close”, “All apps”.\n• “Play”, “Pause”, “Next song”, “Previous song”.\n\n" +
                "English and Arabic both work, and the languages of your keyboard. If NewEra doesn't find the text field of an app, tap the field and speak again.", "audio", "Sound"),
        Answer("How do I call from the car?",
            "Open the phone app of your phone on the car screen. It works there like every other app.\n\n" +
                "An incoming call appears above whatever is open, with Answer and Decline, also one from Messenger or WhatsApp. No app has to be open for it. " +
                "NewEra reads no contacts and no list of calls.", "calls", "Calls and Bluetooth"),
        Answer("Where are my notifications in the car?",
            "A new message appears at the top of the car screen for a moment. The bell in the bar counts what waits. Tap it, or pull down from the upper edge.\n\n" +
                "• Swipe up for the older one, down for the newer one. A swipe to the side clears it.\n" +
                "• “Reply” listens at once. You see your words in the card, and nothing is sent before you tap Send.\n" +
                "• The loudspeaker reads the message aloud.\n• “1 of 3” opens the whole list, where you can clear everything.\n\n" +
                "“Show who writes and what” decides whether others in the car can read along.", "messages", "Calls and notifications"),
        Answer("“I didn't hear anything”, but I spoke",
            "• Tap the microphone, wait a moment, then speak towards the phone. In a bag or under a cover it hears little.\n" +
                "• If the car offers its own microphone, NewEra tries that one by itself. Sound → Microphone chooses it for good.\n" +
                "• If it goes on, send the log. It says whether there was silence, or words that were not understood, but never the words.", "audio", "Sound"),
        Answer("Text and buttons are too small or too large",
            "Interface size (DPI) changes everything on the car screen, App scaling a single app, and Bar size the bar. You see each change in the car at once.", "video", "Picture"),
        Answer("The picture doesn't fill the car screen",
            "NewEra draws the size that the head unit asks for when it connects. Some ask for the size of a small window and go to the whole screen later: " +
                "then black bars stay around the picture. Connect again while CarLife or CarLink fills the screen. If the bars stay, choose the size of your screen " +
                "under Resolution. “Your car” shows what the head unit asked for.", "video", "Picture"),
        Answer("The picture stutters or isn't sharp",
            "A resolution that matches the car screen looks sharpest. If the picture stutters, choose the video quality “${com.headswap.desk.aa.PictureQuality.SMOOTH.title}”.",
            "video", "Picture"),
        Answer("NewEra asks to be activated again",
            "Android ends the activation at every restart and update. NewEra then turns on Wireless debugging and activates itself again, without a new code. " +
                "All it needs from you is a Wi-Fi network; any will do.", "activation", "Activation"),
        Answer("Android says “Restricted setting”",
            "Android holds some permissions back when an app was installed from a file. Tap the permission in NewEra: it opens the right page, and shows the way if Android refuses.",
            "permissions", "Permissions"),
        Answer("What is the Drive Reserve?",
            "The hours in which NewEra may start a connection. A video adds some; without a video or the internet you can take some in advance. A trip that has begun is never cut off.",
            DRIVE_TIME, "Drive Reserve"),
        Answer("The instrument cluster shows no directions",
            "Only some cars ask for directions, and only over CarLife. The page shows what is missing and can send a sample turn to the car.", "cluster", "Instrument cluster"),
    )
}

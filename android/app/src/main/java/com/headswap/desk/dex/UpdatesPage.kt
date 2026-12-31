package com.headswap.desk.dex

import android.app.Activity
import android.widget.Button
import android.widget.LinearLayout
import com.headswap.desk.BuildConfig
import com.headswap.desk.R
import com.headswap.desk.update.UpdateLogic
import com.headswap.desk.update.UpdatePrefs
import com.headswap.desk.update.Updater

/** Everything about updates in one place: the state, the one button that fits it, and what the release brings. */
internal class UpdatesPage(private val activity: Activity, private val ui: DesktopSetupViews, page: LinearLayout, private val changed: () -> Unit) {
    private val prefs = UpdatePrefs(activity)
    private val status: DesktopSetupViews.Status
    private val button: Button
    private val notesTitle: android.widget.TextView
    private val notes: DesktopSetupViews.Card
    private var shownNotes: String? = null
    private var primary: Boolean? = null

    init {
        val state = ui.section(page)
        status = ui.status(state)
        button = with(ui) { button(state, "Check for updates", DesktopSetupViews.Emphasis.SECONDARY) { act() }.underStatus() }
        // Before the news of the version, which can be long.
        val options = ui.card(page, footer = "Each update is checked before Android installs it: its checksum, its package and its signature. Your settings are kept.").rows
        ui.toggle(options, "Check automatically", prefs.enabled, "When NewEra opens") { on ->
            prefs.enabled = on
            if (on) Updater.maybeCheck(activity)
            changed()
        }
        notesTitle = ui.caption(page, "")
        notes = ui.card(page)
    }

    private fun act() {
        val release = Updater.available(activity)
        when {
            Updater.step == Updater.Step.DOWNLOADING -> Updater.cancel()
            Updater.step != Updater.Step.IDLE -> Unit
            release != null -> Updater.install(activity, release)
            else -> Updater.check(activity, manual = true, announce = false)
        }
        changed()
    }

    /** [lock]: an installation ends NewEra, and with it a connection or an activation. */
    fun render(lock: AccessLockPolicy.Lock) {
        val locked = lock != AccessLockPolicy.Lock.NONE
        val release = Updater.available(activity)
        val step = Updater.step
        val installed = "Version ${BuildConfig.VERSION_NAME}"
        val error = Updater.error
        when {
            step == Updater.Step.DOWNLOADING -> status.show(R.drawable.ic_download, DesktopSetupViews.Tone.PROGRESS,
                "Downloading ${UpdateLogic.megabytes(Updater.downloaded)}" + (release?.bytes?.takeIf { it > 0 }?.let { " of ${UpdateLogic.megabytes(it)}" } ?: ""),
                "Android asks before it installs the update.", busy = true)
            step == Updater.Step.CHECKING -> status.show(R.drawable.ic_refresh, DesktopSetupViews.Tone.PROGRESS, "Checking…", "$installed is installed.", busy = true)
            error != null -> status.show(R.drawable.ic_alert, DesktopSetupViews.Tone.WARNING, "That didn't work", error.get(activity))
            release != null -> status.show(R.drawable.ic_download, DesktopSetupViews.Tone.PROGRESS,
                "Version ${release.version} is " + if (Updater.ready == release.version) "downloaded" else "available",
                if (locked) lock.beforeAnUpdate else "You have version ${BuildConfig.VERSION_NAME}.")
            prefs.answeredAt > 0 -> status.show(R.drawable.ic_check, DesktopSetupViews.Tone.SUCCESS, "NewEra is up to date",
                "$installed. Checked ${UpdateLogic.ago(prefs.answeredAt, System.currentTimeMillis())}.")
            else -> status.show(R.drawable.ic_refresh, DesktopSetupViews.Tone.NEUTRAL, installed, "Not checked for updates yet.")
        }
        button.updateText(when {
            step == Updater.Step.DOWNLOADING -> "Cancel"
            release != null && step != Updater.Step.CHECKING -> "Install" + (release.bytes.takeIf { it > 0 }?.let { " (${UpdateLogic.megabytes(it)})" } ?: "")
            else -> "Check for updates"
        })
        button.isEnabled = step == Updater.Step.DOWNLOADING || step == Updater.Step.IDLE && !(locked && release != null)
        val main = release != null && step == Updater.Step.IDLE
        if (primary != main) {
            primary = main
            with(ui) { button.setEmphasis(if (main) DesktopSetupViews.Emphasis.PRIMARY else DesktopSetupViews.Emphasis.SECONDARY) }
        }
        renderNotes(release)
    }

    private fun renderNotes(release: UpdateLogic.Release?) {
        val text = release?.notes ?: prefs.installedNotes(BuildConfig.VERSION_NAME)
        val title = if (release != null) "New in version ${release.version}" else "New in this version"
        notesTitle.updateText(title)
        if (text == shownNotes) return
        shownNotes = text
        notes.rows.removeAllViews()
        val items = UpdateLogic.whatsNew(text)
        for (item in items) ui.note(notes.rows, item.title, item.text)
        notes.visible(items.isNotEmpty())
        notesTitle.visibility = if (items.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
    }

    private fun android.widget.TextView.updateText(value: String) { if (text.toString() != value) text = value }
}

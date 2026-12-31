package com.headswap.desk.dex

import android.widget.LinearLayout
import com.headswap.desk.R
import com.headswap.desk.dex.HealthCheckPolicy.Finding
import com.headswap.desk.dex.HealthCheckPolicy.Group
import com.headswap.desk.dex.HealthCheckPolicy.Item

/** Shows the phone’s current checks, with a direct action for each result. */
internal class ConnectionCheckPage(
    private val ui: DesktopSetupViews,
    private val page: LinearLayout,
    private val fix: (Item) -> Unit,
) {
    private val status = ui.status(ui.connectionPanel(page, "Phone diagnostics"))
    private val cards = mapOf(
        Group.CURRENT to ui.card(page, "Current issues"),
        Group.SUGGESTION to ui.card(page, "Suggestions"),
        Group.HISTORY to ui.card(page, "Last drive"),
    )
    private var shown: List<Finding>? = null

    fun render(check: () -> List<Finding>) {
        if (!page.isShown) return
        val findings = check()
        if (shown == findings) return
        val groups = findings.groupBy { it.item.group }
        val oldGroups = shown?.groupBy { it.item.group }
        shown = findings
        val hasIssues = Group.CURRENT in groups
        status.show(
            if (hasIssues) R.drawable.ic_alert else R.drawable.ic_check,
            if (hasIssues) DesktopSetupViews.Tone.WARNING else DesktopSetupViews.Tone.SUCCESS,
            HealthCheckPolicy.title(findings),
            if (hasIssues) "Open an issue to see what to do next."
            else "The phone checks passed. Connect to your car to verify projection.",
        )
        for ((group, card) in cards) {
            val entries = groups[group].orEmpty()
            if (oldGroups != null && oldGroups[group].orEmpty() == entries) continue
            card.rows.removeAllViews()
            for (entry in entries) {
                val current = group == Group.CURRENT
                ui.notice(card.rows, if (current) R.drawable.ic_alert else R.drawable.ic_info,
                    if (current) DesktopSetupViews.Tone.WARNING else DesktopSetupViews.Tone.NEUTRAL, null) {
                    fix(entry.item)
                }.apply {
                    title(entry.title)
                    summary(entry.detail)
                }
            }
            card.visible(entries.isNotEmpty())
        }
    }

    companion object {
        const val ID = "connection-check"
    }
}

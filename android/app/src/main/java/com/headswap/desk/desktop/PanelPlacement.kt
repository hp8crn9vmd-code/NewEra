package com.headswap.desk.desktop

import com.headswap.desk.dex.FrontTask

/** Unknown task state can result from ActivityManager overload. It never grants input, media or
 * foreground authorization; it only keeps a previously observed, still-owned window alive. */
internal object PanelPlacement {
    fun lost(confirmed: Boolean, state: Int?, leaseAlive: Boolean, initialDeadlineReached: Boolean): Boolean {
        if (!leaseAlive) return true
        return if (confirmed) state == 0 else initialDeadlineReached && state != 2
    }

    fun pollDelay(confirmed: Boolean, state: Int?, previous: Long): Long = when {
        !confirmed -> 300L
        state == 1 || state == 2 -> 1_000L
        else -> (previous * 2).coerceIn(1_000L, 5_000L)
    }
}

/** A launch that Android accepted does not prove that the app is on the car screen. */
internal object AppPlacement {
    enum class Step { OPENED, WAIT, OTHER_WAY, FAILED }

    const val POLL_MS = 200L
    const val PATIENCE_MS = 2_500L
    /** An app that ends by itself does so in its first moments. */
    const val SETTLE_MS = 3_000L

    /**
     * [state] of the app on the car screen: 2 in front, 1 there but not in front, 0 not there, anything else unknown.
     * [handedOver]: the page in front is there because of this app, see [AppHandover].
     * [covered]: a launcher is in front meanwhile, so there is time to ask again. Without one an unknown state
     * opens the window at once. In both cases an unknown state never hides an app that may be there.
     */
    fun step(state: Int?, waitedMs: Long, lastWay: Boolean, handedOver: Boolean = false, covered: Boolean = true): Step = when {
        state == 2 || handedOver -> Step.OPENED
        state !in 0..1 && !covered -> Step.OPENED
        waitedMs < PATIENCE_MS -> Step.WAIT
        state != 0 -> Step.OPENED
        lastWay -> Step.FAILED
        else -> Step.OTHER_WAY
    }

    /** The app is gone and nothing else is in its window. Another page there may be the one the app led to. */
    fun leftEmpty(state: Int?, front: FrontTask?): Boolean = state == 0 && front?.isEmpty == true
}

/**
 * Some icons only lead on to another app: a web app opens the browser, an assistant opens the search app. Android then
 * lists that other app on the car screen and not the one that was tapped, which is not a failed launch.
 */
internal class AppHandover {
    /** Tapped app to the app that came for it. A later tap may lead to the very page that is in front already. */
    private val receivers = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Whether the page in front came with this launch of [app]. [before]: what was in front before it. */
    fun came(app: String, before: FrontTask?, now: FrontTask?): Boolean {
        if (now == null || now.isEmpty) return false
        if (standsIn(app, now)) return true
        if (before == null || (before.taskId == now.taskId && before.page == now.page)) return false
        now.shown?.let { receivers[app] = it }
        return true
    }

    /** Whether the page in front belongs to [app]: its own task, or the app that it led to earlier. */
    fun standsIn(app: String, now: FrontTask?): Boolean =
        now != null && !now.isEmpty && (now.owner == app || (now.shown != null && now.shown == receivers[app]))
}

/**
 * Back on the first page of an app ends the app or moves it behind. Android then shows whatever lay below it on that
 * display: an app that was opened earlier, or nothing. The driver asked for neither, so the car screen goes to its
 * own pages, and the app stays one of the open ones.
 */
internal object PaneBack {
    const val POLL_MS = 90L
    /** Apps save and close something first. Later than this nobody expects the page to change any more. */
    const val PATIENCE_MS = 1_500L

    /**
     * [before]: what was in front when Back was pressed. [standsIn]: the page in front now belongs to the chosen app, as
     * after Back in a browser that the app itself had opened. Whatever is unknown never takes an app away.
     */
    fun left(before: FrontTask?, now: FrontTask?, standsIn: Boolean): Boolean = when {
        now == null -> false
        now.isEmpty -> true
        before == null || before.isEmpty || before.taskId == now.taskId -> false
        else -> !standsIn
    }
}

/** What is in front while a launcher with its own app pages is selected. */
internal object DashboardTarget {
    /**
     * [wanted]: the launcher asked to show the app area. [appOpen]: an app is there, not the app list of
     * Android Desktop. [ownPages]: the launcher has an app list of its own, so the other one would only
     * confuse. [openingBehind]: the new app is not there yet, and the launcher was in front.
     */
    fun visible(wanted: Boolean, appOpen: Boolean, ownPages: Boolean, openingBehind: Boolean): Boolean =
        wanted && !openingBehind && (appOpen || !ownPages)
}

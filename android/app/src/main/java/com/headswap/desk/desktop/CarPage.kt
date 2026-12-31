package com.headswap.desk.desktop

import android.app.Activity
import java.lang.ref.WeakReference

/** The page of NewEra that lies under everything on the car screen. Main thread only. */
internal object CarPage {
    private var page = WeakReference<Activity>(null)

    fun opened(activity: Activity) { page = WeakReference(activity) }
    fun closed(activity: Activity) { if (page.get() === activity) page.clear() }

    /** Draws it once more, so that a car display that works has to give a new picture. false: there is no such page. */
    fun redraw(): Boolean {
        val view = page.get()?.takeIf { !it.isFinishing && !it.isDestroyed }?.window?.peekDecorView()?.takeIf { it.isAttachedToWindow } ?: return false
        view.invalidate()
        return true
    }
}

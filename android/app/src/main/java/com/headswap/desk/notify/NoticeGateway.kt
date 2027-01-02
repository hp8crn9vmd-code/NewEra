package com.headswap.desk.notify

import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * What a launcher of another author may know and ask for: how many notifications there are, and that NewEra shows them.
 * It never learns what they say.
 */
internal object NoticeGateway {
    private val main = Handler(Looper.getMainLooper())

    fun status(displayId: Int): Bundle = Bundle().apply {
        val on = CarNotices.enabled(displayId)
        putBoolean("enabled", on)
        putBoolean("connected", on && CarNotices.connected)
        putBoolean("fresh", on && CarNotices.fresh)
        putInt("count", if (on) CarNotices.waiting else 0)
    }

    fun show(displayId: Int): Boolean = CarNotices.enabled(displayId) && main.post { CarNotices.page(displayId)?.toggle() }

    fun open(displayId: Int, key: String, packageName: String): Boolean = key.length <= 1024 && CarNotices.enabled(displayId) &&
        main.post { if (CarNotices.ways(key)?.pkg == packageName) CarNotices.page(displayId)?.open(key) }
}

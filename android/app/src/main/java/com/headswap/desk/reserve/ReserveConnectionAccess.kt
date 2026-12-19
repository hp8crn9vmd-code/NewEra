package com.headswap.desk.reserve

import android.content.Context
import com.headswap.desk.BuildConfig

/** One adapter for UI, USB scanning and service admission; no production access is granted by a test balance. */
internal object ReserveConnectionAccess {
    val labEnabled: Boolean get() = BuildConfig.RESERVE_CONNECTION_LAB

    fun denial(context: Context, establishedSession: Boolean = false): String? {
        if (!labEnabled || establishedSession) return null
        // This build can only request official test creatives, never commercial rewards.
        check(!ReserveTestAds.PRODUCTION_ENABLED)
        val seconds = runCatching { ReserveTestStore(context).remaining() }.getOrDefault(0)
        return if (ReserveConnectionPolicy.mayStart(labEnabled, seconds, establishedSession)) null
        else ReserveConnectionPolicy.EMPTY_MESSAGE
    }
}

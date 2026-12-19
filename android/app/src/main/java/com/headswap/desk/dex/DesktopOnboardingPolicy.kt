package com.headswap.desk.dex

/** Existing installations keep their implicit Android Desktop as well as any explicit profile. */
internal object DesktopOnboardingPolicy {
    @Suppress("UNUSED_PARAMETER")
    fun initialProfile(saved: Int?, existingPreferences: Boolean): Int =
        if (saved == DesktopModePolicy.SAMSUNG_DEX) saved else DesktopModePolicy.ANDROID_DESKTOP

    fun canComplete(reviewed: Boolean, profileAvailable: Boolean, accessReady: Boolean): Boolean =
        reviewed && profileAvailable && accessReady
}

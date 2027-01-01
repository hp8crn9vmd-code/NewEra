package com.headswap.desk.reserve

import android.app.Activity
import android.content.Intent
import android.net.Uri
import com.headswap.desk.AppLog

/**
 * The Smartlink of the ad network Adsterra: one page of an advertiser, opened in the browser of the phone by a tap on
 * "Support NewEra" and by nothing else. Adsterra has no package for apps, and its codes for banners are meant for
 * websites. Nothing is given for the visit, because ad networks refuse visits that somebody is rewarded for.
 */
internal object SupportLink {
    const val PAGE = "https://asiafilm.org/4/8e0ce048c8a2201741ee75f805ca1555"
    const val PRIVACY = "https://adsterra.com/privacy-policy-managed"

    /** Whoever turned ads off sees no offer of one, and nobody is led into a browser while the car is involved. */
    fun offered(adsAllowed: Boolean, carInvolved: Boolean) = adsAllowed && !carInvolved

    /** False when no browser of this phone takes the page. */
    fun open(host: Activity): Boolean = runCatching {
        host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PAGE)).addCategory(Intent.CATEGORY_BROWSABLE))
    }.isSuccess.also { AppLog.i("ads: support page ${if (it) "opened" else "has no browser"}", ui = false) }
}

package com.headswap.desk.reserve

/** When a banner that was asked for is given up, and when it stays. */
internal object BannerPolicy {
    const val WIDTH_DP = 320
    const val HEIGHT_DP = 50
    const val ANSWER_MS = 45_000L
    const val AGAIN_MS = 120_000L

    /** The service never said yes or no. */
    fun silent(shown: Boolean, waited: Long) = !shown && waited > ANSWER_MS

    /** The service looks for a new ad from time to time. When it finds none, the one on the page stays. */
    fun stays(shown: Boolean, couldNotBeShown: Boolean) = shown && !couldNotBeShown

    /** Zero is a page that was not measured yet. */
    fun fits(widthDp: Float) = widthDp <= 0f || widthDp >= WIDTH_DP
}

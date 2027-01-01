package com.headswap.desk.reserve

/** When a banner that was asked for is given up, and when it stays. */
internal object BannerPolicy {
    const val WIDTH_DP = 320
    const val HEIGHT_DP = 50
    const val ANSWER_MS = 45_000L
    /** The page may be left and come back. A banner that has come waits this long for it. */
    const val KEEP_MS = 10 * 60_000L

    /** How long until the next attempt after [failures] in a row: soon at first, since a visit to the page is short. */
    fun again(failures: Int) = if (failures <= 4) 30_000L else 120_000L

    /** The service never said yes or no. */
    fun silent(shown: Boolean, waited: Long) = !shown && waited > ANSWER_MS

    /** The service looks for a new ad from time to time. When it finds none, the one on the page stays. */
    fun stays(shown: Boolean, couldNotBeShown: Boolean) = shown && !couldNotBeShown

    /** The banner of Adsterra is for the time in which the service was asked and has none. Without the internet nobody has. */
    fun spare(ready: Boolean, banner: Banner, video: Video) = if (ready) banner == Banner.NONE else video == Video.NONE
    /** How long until Adsterra is asked again after it was asked, whatever it said. */
    const val SPARE_MS = 5 * 60_000L

    /** Zero is a page that was not measured yet. */
    fun fits(widthDp: Float) = widthDp <= 0f || widthDp >= WIDTH_DP
}

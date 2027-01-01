package com.headswap.desk.reserve

import android.os.Build

/**
 * The banner of the ad network Adsterra. It has no package for apps, only a code for pages, so [WebBanner] shows a page that
 * holds this code and nothing else. It is asked only while LevelPlay has no banner.
 */
internal object Adsterra {
    const val NAME = "Adsterra"
    /** The banner unit 320 × 50 of the dashboard. Its code is public: every page with this banner contains it. */
    const val KEY = "3a710467dd4ebbe387fd94ca39d6f850"
    const val SCRIPT = "https://bauval.org/22/$KEY"
    /** NewEra's own site, for which the unit was made. */
    const val SITE = "https://hp8crn9vmd-code.github.io/NewEra/"
    const val PRIVACY = "https://adsterra.com/privacy-policy-managed"
    private val EMULATORS = setOf("ranchu", "goldfish", "cutf_cvm", "robolectric")

    /** A visit from a test is a false one, and a network closes accounts for them. So no emulator ever asks. */
    fun offered(hardware: String = Build.HARDWARE) = hardware !in EMULATORS

    /** The code as the dashboard gives it, alone on a page. */
    val page = """
        <!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>html,body{margin:0;padding:0;overflow:hidden;background:transparent}</style></head><body>
        <script>atOptions={'key':'$KEY','format':'iframe','height':${BannerPolicy.HEIGHT_DP},'width':${BannerPolicy.WIDTH_DP},'params':{}};</script>
        <script data-cfasync="false" src="$SCRIPT"></script>
        </body></html>""".trimIndent()
}

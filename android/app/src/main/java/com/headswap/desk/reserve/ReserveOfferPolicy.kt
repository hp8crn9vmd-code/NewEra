package com.headswap.desk.reserve

import com.headswap.desk.reserve.ReservePolicy.HOUR

/** Where the next video stands. NONE: the ad service was reached or tried, and has nothing to show. */
internal enum class Video { IDLE, LOADING, READY, NONE, OFFLINE }

/** Where the banner stands. NONE: every network was asked and has nothing to show. */
internal enum class Banner { IDLE, LOADING, READY, NONE, OFFLINE }

/** The one thing that can be done about the Drive Reserve now, in the words of its button. */
internal object ReserveOfferPolicy {
    enum class Act { ALLOW, WATCH, ADVANCE, AGAIN, WAIT, FULL }
    /** [adds] is what a tap can bring. */
    data class Offer(val act: Act, val label: String, val detail: String, val adds: Long = 0)

    /** [owed]: hours in advance that are not paid back; [wait]: how long until there may be more of them. */
    fun offer(adsAllowed: Boolean, video: Video, left: Long, owed: Long, wait: Long): Offer {
        val adds = ReservePolicy.videoAdds(owed)
        val lent = "${ReservePolicy.ADVANCE / HOUR} hours in advance"
        val watch = if (adds < ReservePolicy.VIDEO) "One video, less the ${(ReservePolicy.VIDEO - adds) / HOUR} hours you had in advance."
            else "One video on the phone · Offline ready"
        val why = if (video == Video.OFFLINE) "The phone is offline." else "There is no video right now."
        val again = if (video == Video.OFFLINE) "Try again" else "Look again"
        return when {
            !ReservePolicy.hasRoom(left) -> Offer(Act.FULL, "", "You can recharge below ${(ReservePolicy.MAX - ReservePolicy.VIDEO) / HOUR} hours.")
            !adsAllowed -> Offer(Act.ALLOW, "Recharge Reserve +${adds / HOUR}H", watch, adds)
            video == Video.READY -> Offer(Act.WATCH, "Recharge Reserve +${adds / HOUR}H", watch, adds)
            video == Video.IDLE || video == Video.LOADING -> Offer(Act.WAIT, "Looking for a video…", "It adds ${adds / HOUR} hours.")
            left >= ReservePolicy.LOW -> Offer(Act.AGAIN, again, if (video == Video.OFFLINE) "$why A video needs the internet." else why)
            wait > 0 -> Offer(Act.AGAIN, again, "$why\n$lent again in ${ReservePolicy.text((wait + HOUR - 1) / HOUR * HOUR)}.")
            else -> Offer(Act.ADVANCE, "Take $lent", "$why\nThe next video then adds ${ReservePolicy.videoAdds(owed + ReservePolicy.ADVANCE) / HOUR} hours.",
                ReservePolicy.ADVANCE)
        }
    }

    /** The same for the settings, where nothing can be tapped. */
    fun state(video: Video): String = when (video) {
        Video.IDLE -> "The home page looks for the next video."
        Video.LOADING -> "Looking for a video…"
        Video.READY -> "A video is ready on the home page."
        Video.NONE -> "The ad service has no video right now. The home page looks again by itself."
        Video.OFFLINE -> "The phone is offline. A video needs the internet."
    }

    /** Both, one below the other. A banner is never missed for long without a word about why. */
    fun state(video: Video, banner: Banner): String = if (video == Video.OFFLINE && banner == Banner.OFFLINE) "The phone is offline. Ads need the internet."
        else state(video) + "\n" + when (banner) {
            Banner.IDLE -> "The banner is looked for while the home page is open and no car is connected."
            Banner.LOADING -> "Looking for a banner…"
            Banner.READY -> "The banner is at the bottom of the home page."
            Banner.NONE -> "No ad network has a banner right now. The home page asks again by itself."
            Banner.OFFLINE -> "The phone is offline. A banner needs the internet."
        }

    /** Why no ad comes, and what can be done about it, in the order in which it helps. */
    fun why(video: Video, banner: Banner, personal: Boolean): String = state(video, banner) + "\n\n" + when {
        video == Video.OFFLINE || banner == Banner.OFFLINE -> "Ads come once the phone is online again."
        banner == Banner.READY && video == Video.READY -> "Everything works."
        banner != Banner.NONE && video != Video.NONE -> "The networks are asked while the home page is open."
        personal -> "NewEra asked every network. Whether one has an ad depends on the country, the phone and the hour, and some have none for an app that is in no store."
        else -> "NewEra asked every network. Several answer only for people who allow personal ads."
    }

    /** Codes of the LevelPlay SDK that speak of the connection and not of the ads. */
    fun missing(code: Int?, online: Boolean) = if (!online || code == NO_INTERNET) Video.OFFLINE else Video.NONE
    private const val NO_INTERNET = 520

    /** An answer of the ad service for the log: no addresses, no identifiers. */
    fun clean(text: String): String = text.replace(Regex("https?://\\S+"), "…").replace(Regex("[0-9A-Za-z-]*\\d[0-9A-Za-z-]{7,}"), "…")
        .replace(Regex("\\s+"), " ").trim().take(120)
}

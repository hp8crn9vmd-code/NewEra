package com.headswap.desk.reserve

import com.headswap.desk.reserve.ReservePolicy.HOUR

/** Where the next video stands. NONE: the ad service was reached or tried, and has nothing to show. */
internal enum class Video { IDLE, LOADING, READY, NONE, OFFLINE }

/** The one thing that can be done about the drive time now, in the words of its button. */
internal object ReserveOfferPolicy {
    enum class Act { ALLOW, WATCH, FREE, AGAIN, WAIT, FULL }
    data class Offer(val act: Act, val label: String, val detail: String)
    private const val ADD = "Add ${ReservePolicy.VIDEO / HOUR} hours"

    fun offer(adsAllowed: Boolean, video: Video, left: Long, freeWait: Long): Offer {
        val low = left < ReservePolicy.LOW
        return when {
            !ReservePolicy.hasRoom(left) -> Offer(Act.FULL, "", "You can add more when less than ${(ReservePolicy.MAX - ReservePolicy.VIDEO) / HOUR} hours are left.")
            !adsAllowed -> Offer(Act.ALLOW, ADD, "Watch one video on the phone.")
            video == Video.READY -> Offer(Act.WATCH, ADD, "Watch one video on the phone.")
            video == Video.OFFLINE -> Offer(Act.AGAIN, "Try again", "The phone is offline. A video needs the internet.")
            video == Video.NONE && low && freeWait <= 0 -> Offer(Act.FREE, "Take ${ReservePolicy.FREE / HOUR} free hours",
                "There is no video right now. The hours are free once a day.")
            video == Video.NONE && low -> Offer(Act.AGAIN, "Look again",
                "There is no video right now. Free hours again in ${ReservePolicy.text((freeWait + HOUR - 1) / HOUR * HOUR)}.")
            video == Video.NONE -> Offer(Act.AGAIN, "Look again", "There is no video right now.")
            else -> Offer(Act.WAIT, "Looking for a video…", "It adds ${ReservePolicy.VIDEO / HOUR} hours.")
        }
    }

    /** Codes of the LevelPlay SDK that speak of the connection and not of the ads. */
    fun missing(code: Int?, online: Boolean) = if (!online || code == NO_INTERNET) Video.OFFLINE else Video.NONE
    private const val NO_INTERNET = 520

    /** An answer of the ad service for the log and the settings page: no addresses, no identifiers. */
    fun clean(text: String): String = text.replace(Regex("https?://\\S+"), "…").replace(Regex("[0-9A-Za-z-]*\\d[0-9A-Za-z-]{7,}"), "…")
        .replace(Regex("\\s+"), " ").trim().take(120)
}

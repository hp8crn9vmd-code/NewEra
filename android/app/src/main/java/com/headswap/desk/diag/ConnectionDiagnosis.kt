package com.headswap.desk.diag

/** How one connection to the car went. Nothing here says which car, phone or person it was. */
data class ConnectionRecord(
    val endedAt: Long,
    val seconds: Int,
    /** Received data or reached protocol negotiation. */
    val heard: Boolean = true,
    val picture: Boolean = true,
    /** The connection broke; false if the person or NewEra ended it. */
    val lost: Boolean = true,
    /** It broke while the head unit showed its own menu or the camera. */
    val paused: Boolean = false,
    /** The head unit turned the CarLife login down. */
    val refused: Boolean = false,
    val air: Boolean = false,
    val died: Death = Death.NO,
    val protocol: Protocol = Protocol.CARLIFE,
    val stage: Stage? = null,
    /** A protocol reason code, without exception text, addresses or PINs. */
    val endReason: String? = null,
) {
    /** What ended the whole app in the middle of a connection. */
    enum class Death { NO, ANDROID, FAULT }
    enum class Protocol { CARLIFE, CARLINK }
    enum class Stage { CONNECTING, NEGOTIATING, WAITING_FOR_DESKTOP, STREAMING }

    val startedAt: Long get() = endedAt - seconds * 1000L

    fun write(): String = listOf(endedAt, seconds, bit(heard), bit(picture), bit(lost), bit(paused), bit(refused), bit(air),
        died.name, protocol.name, stage?.name.orEmpty(), endReason.orEmpty()).joinToString(",")

    companion object {
        private fun bit(value: Boolean) = if (value) 1 else 0

        fun read(line: String): ConnectionRecord? {
            val part = line.split(',')
            if (part.size != 9 && part.size != 12) return null
            fun flag(index: Int) = part[index] == "1"
            val protocol = if (part.size == 9) Protocol.CARLIFE
                else Protocol.entries.firstOrNull { it.name == part[9] } ?: return null
            return ConnectionRecord(part[0].toLongOrNull() ?: return null, part[1].toIntOrNull() ?: return null, flag(2), flag(3), flag(4),
                flag(5), flag(6), flag(7), Death.entries.firstOrNull { it.name == part[8] } ?: return null, protocol,
                Stage.entries.firstOrNull { it.name == part.getOrNull(10) }, part.getOrNull(11)?.takeIf(String::isNotEmpty))
        }
    }
}

/**
 * What went wrong on the last drive, from what NewEra saw itself. It names a cause only where the connections show one;
 * a single break says nothing, because every drive ends with one. The causes and most of the advice come from the
 * diagnosis rules of HeadSwap (GPL-3.0, tools/logdiag_rules.json).
 */
object ConnectionDiagnosis {
    enum class Cause { ENDED_BY_ANDROID, FAULT, PAIRING, REFUSED, SILENT, NO_PICTURE, AFTER_OWN_MENU, SHORT, UNSTABLE }
    data class Result(val cause: Cause, val title: String, val evidence: String, val steps: List<String>)

    private const val SAME_DRIVE_MS = 30 * 60_000L
    /** The car came back sooner than a person plugs a cable in again after parking. */
    private const val CAME_BACK_MS = 45_000L
    private const val CURRENT_MS = 3 * 24 * 3_600_000L
    private const val SETTLED_S = 600
    private const val SHORT_S = 20

    fun check(records: List<ConnectionRecord>, now: Long): Result? {
        val trip = lastDrive(records.sortedBy { it.endedAt })
        val last = trip.lastOrNull() ?: return null
        if (now - last.endedAt !in 0..CURRENT_MS) return null
        val death = trip.lastOrNull { it.died != ConnectionRecord.Death.NO }
        if (death != null) return if (death.died == ConnectionRecord.Death.ANDROID) endedByAndroid() else fault()
        if (last.picture && last.seconds >= SETTLED_S) return null // It works now.

        val drive = trip.takeLastWhile { it.protocol == last.protocol && it.air == last.air }
        if (last.protocol == ConnectionRecord.Protocol.CARLINK) return carLink(drive, last)

        val all = drive.size
        val refused = drive.count { it.refused && !it.picture }
        if (refused >= 2 && last.refused) return Result(Cause.REFUSED, "The car turned NewEra down",
            "$refused of $all connections were refused by the head unit.",
            listOf("Restart the head unit: switch the car off for a few minutes.", "Connect again and open CarLife on the car screen.",
                "If it stays like this, send the log. It holds what the head unit asked for."))
        val silent = drive.count { !it.heard }
        if (silent >= 2 && !last.heard) return Result(Cause.SILENT, "The car doesn't answer",
            "$silent of $all connections opened, but the head unit sent nothing.",
            listOf("Open CarLife on the car screen, then plug the cable in again.", "Restart the head unit: switch the car off for a few minutes.",
                "If the original Baidu CarLife is installed on the phone, remove it: only one of the two can answer the car."))
        val dark = drive.count { it.heard && !it.picture && it.seconds >= 5 }
        if (dark >= 2 && !last.picture) return Result(Cause.NO_PICTURE, "Connected, but no picture",
            "$dark of $all connections ended before a picture appeared.",
            listOf("Choose 1280 × 720 on the page Picture.", "Try another data cable and another USB port of the car.", "If nothing changes, send the log."))

        val breaks = breaks(drive)
        val inMenu = breaks.count { it.paused }
        if (inMenu >= 2 && inMenu * 2 > breaks.size) return Result(Cause.AFTER_OWN_MENU, "The car hangs up in its own menu",
            "$inMenu times the connection broke while the car showed its own menu or the camera.",
            listOf("NewEra connects again by itself.", "Send the log and tell which car it is: such head units need a rule of their own."))
        val short = breaks.count { it.seconds < SHORT_S }
        if (short >= 4) return Result(Cause.SHORT, "The car hangs up after a few seconds",
            "$short connections broke within $SHORT_S seconds.",
            listOf("Choose 1280 × 720 on the page Picture: some head units don't take large pictures.", "Try another data cable.", "Send the log and tell which car it is."))
        return unstable(breaks.size, last.air)
    }

    private fun carLink(drive: List<ConnectionRecord>, last: ConnectionRecord): Result? {
        if (last.endReason in pairingReasons) {
            val pairing = drive.takeLastWhile { it.endReason in pairingReasons }.size
            return if (pairing < 2) null else Result(Cause.PAIRING, "CarLink pairing needs attention",
                "$pairing consecutive connections stopped during pairing.",
                listOf("Open CarLink on the car screen and accept the pairing prompt.",
                    "Enter the PIN currently shown by the head unit when NewEra asks for it."))
        }
        val recovered = last.picture && last.endReason == null
        val failed = (if (recovered) drive.dropLast(1) else drive).takeLastWhile { it.endReason in linkFailures }
        if (failed.isEmpty()) return null
        val silent = failed.count { !it.heard }
        val retry = if (last.air) "connect over Wi-Fi again" else "plug the cable in again"
        if (silent >= 2 && !last.heard) return Result(Cause.SILENT, "The car doesn't answer",
            "$silent CarLink connections ended before the head unit started negotiating.",
            listOf("Open CarLink on the car screen, then $retry.", "If this continues, send the connection log."))
        val dark = failed.count { it.heard && !it.picture && it.seconds >= 5 }
        if (dark >= 2 && last.heard && !last.picture) return Result(Cause.NO_PICTURE, "CarLink ended before the desktop appeared",
            "$dark CarLink connections ended after negotiation began but before a desktop frame was sent.",
            listOf("Open CarLink on the car screen, then $retry.", "If this continues, send the connection log."))
        // The last attempt may have recovered or ended normally. Use it to complete the outage pattern.
        return unstable(breaks(if (recovered) failed + last else failed).size, last.air)
    }

    private val pairingReasons = setOf("DENIED", "REJECTED", "PAIR_AGAIN", "APPROVAL_REQUIRED")
    private val linkFailures = setOf("LOST", "TIMEOUT")

    private fun breaks(drive: List<ConnectionRecord>) =
        drive.zipWithNext().filter { (one, next) -> one.lost && one.picture && next.startedAt - one.endedAt <= CAME_BACK_MS }.map { it.first }

    private fun unstable(count: Int, air: Boolean): Result? {
        if (count < 3) return null
        return if (air) Result(Cause.UNSTABLE, "The Wi-Fi connection keeps breaking",
            "It broke $count times on the last drive.",
            listOf("Don't keep the phone in a closed compartment or a metal holder.", "Turn off Wi-Fi power saving on the phone.", "Compare with the cable: it is the most reliable way."))
        else Result(Cause.UNSTABLE, "The cable connection keeps breaking", "It broke $count times on the last drive.",
            listOf("Use a short data cable of good quality, without a hub or an adapter.", "Use the USB port with the phone symbol.",
                "If it happens when you start the engine or open a menu of the car, send the log and describe the moment."))
    }

    private fun endedByAndroid() = Result(Cause.ENDED_BY_ANDROID, "Android ended NewEra on the road",
        "The phone needed memory or saved power, and closed NewEra during a connection.",
        listOf("Set the battery use of NewEra to “Unrestricted”.", "On phones by Xiaomi, vivo, Honor and Huawei: allow automatic start for NewEra.",
            "Lock NewEra in the list of recent apps, if the phone can do that."))

    private fun fault() = Result(Cause.FAULT, "NewEra stopped with a fault", "It happened during a connection. The log holds the reason.",
        listOf("Send the log, so that the fault can be fixed."))

    /** The connections without a pause of half an hour before the last one. */
    private fun lastDrive(sorted: List<ConnectionRecord>): List<ConnectionRecord> {
        var first = sorted.size - 1
        while (first > 0 && sorted[first].startedAt - sorted[first - 1].endedAt < SAME_DRIVE_MS) first--
        return if (sorted.isEmpty()) sorted else sorted.subList(first, sorted.size)
    }
}

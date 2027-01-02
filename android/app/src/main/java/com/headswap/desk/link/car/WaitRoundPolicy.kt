package com.headswap.desk.link.car

/**
 * NewEra waits for a wireless head unit in rounds: it opens six ports, tells the network about itself and waits. Another
 * CarLife app on the phone may have the same ports open. That one is often gone a moment later, so NewEra asks again
 * instead of ending the wait for a car that is there.
 */
object WaitRoundPolicy {
    enum class End {
        /** The car is near by its Bluetooth: the next round begins. */
        NEXT_ROUND,
        /** Nobody came in the whole time. */
        NOBODY_CAME,
        /** Another app kept the ports. */
        PORTS_TAKEN,
        /** Android refused to listen. */
        FAILED,
    }

    /**
     * How long until the ports are asked for again, null if that is enough. Somebody who tapped Connect looks at the phone
     * and soon wants to hear what is wrong. With a car that came by itself there is the whole round for it.
     */
    fun portsAgainMs(tries: Int, auto: Boolean, waitedMs: Long, roundMs: Long): Long? {
        val pause = if (tries < QUICK_TRIES) QUICK_MS else SLOW_MS
        return pause.takeIf { (auto || tries < QUICK_TRIES) && waitedMs + it < roundMs }
    }

    fun end(auto: Boolean, portsTaken: Boolean, waitedMs: Long, roundMs: Long): End = when {
        // Ports that stayed taken for a whole round: the car is still near, and the other app may be gone by now.
        auto && (waitedMs >= roundMs || portsTaken) -> End.NEXT_ROUND
        portsTaken -> End.PORTS_TAKEN
        waitedMs >= roundMs -> End.NOBODY_CAME
        else -> End.FAILED
    }

    /** What the system says when somebody else has the port, on Android and on a computer. */
    fun taken(error: String?): Boolean = error != null &&
        ("EADDRINUSE" in error || error.contains("address already in use", ignoreCase = true))

    const val QUICK_TRIES = 5
    const val QUICK_MS = 3_000L
    const val SLOW_MS = 20_000L
}

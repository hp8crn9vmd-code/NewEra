package com.headswap.desk.reserve

internal object LocalReserveClock {
    fun remaining(balance: Long, savedBoot: Int, savedElapsed: Long, savedWall: Long,
                  boot: Int, elapsed: Long, wall: Long): Long {
        if (balance !in 0..216000000L || savedBoot < 0 || boot < savedBoot ||
            savedElapsed < 0 || savedWall < 0 || elapsed < 0 || wall < 0) return 0
        val spent = if (boot == savedBoot) {
            if (elapsed < savedElapsed) return 0
            elapsed - savedElapsed
        } else {
            if (wall < savedWall) return 0
            maxOf(wall - savedWall, elapsed)
        }
        return (balance - spent).coerceAtLeast(0)
    }

    const val FREE_INTERVAL_MS = 86_400_000L

    /**
     * Milliseconds until the next no-ad grant, 0 when due. Within one boot only the monotonic clock
     * counts, so changing the phone's date gives nothing. A clock set back after a reboot waits.
     */
    fun freeWait(savedBoot: Int, savedElapsed: Long, savedWall: Long,
                 boot: Int, elapsed: Long, wall: Long): Long {
        val passed = if (boot == savedBoot) elapsed - savedElapsed else wall - savedWall
        if (boot < savedBoot || passed < 0) return FREE_INTERVAL_MS
        return (FREE_INTERVAL_MS - passed).coerceAtLeast(0)
    }
}

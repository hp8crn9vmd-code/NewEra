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
}

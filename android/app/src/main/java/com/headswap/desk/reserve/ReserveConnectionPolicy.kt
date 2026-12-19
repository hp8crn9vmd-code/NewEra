package com.headswap.desk.reserve

/**
 * Isolated lab contract. Setup remains available with zero credit; a new transport may
 * start only with a positive test reserve. Never disconnect an already established
 * session on expiry. Ordinary release builds do not enforce this test-only contract.
 */
internal object ReserveConnectionPolicy {
    fun mayStart(labEnabled: Boolean, remainingSeconds: Long, establishedSession: Boolean): Boolean =
        !labEnabled || establishedSession || remainingSeconds > 0L

    const val EMPTY_MESSAGE = "Reserve empty · recharge before connecting"
}

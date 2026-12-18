package newera.desk.input

/** Two Back presses within [windowMs] mean "go to the desktop"; the second press is not sent as Back. */
class BackGesture(private val windowMs: Long = 400, private val clock: () -> Long) {
    private var last = Long.MIN_VALUE / 2

    /** True when this press completes a double press. */
    fun press(): Boolean {
        val now = clock()
        val double = now - last <= windowMs
        last = if (double) Long.MIN_VALUE / 2 else now
        return double
    }
}

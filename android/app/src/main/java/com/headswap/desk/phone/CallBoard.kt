package com.headswap.desk.phone

/** A call as the car shows it. [since] is the clock time at which the two began to speak, 0 while it is not known. */
internal data class CarCall(
    val id: Int,
    val state: State,
    val number: String = "",
    /** What Android calls the other end, if it knows more than the number. */
    val name: String = "",
    val hidden: Boolean = false,
    val outgoing: Boolean = false,
    val since: Long = 0,
    val conference: Boolean = false,
    val canHold: Boolean = false,
    val canMerge: Boolean = false,
) {
    enum class State { RINGING, DIALING, ACTIVE, HELD }
}

/** Where the voice goes. */
internal data class CallSound(val route: Route, val choices: List<Route>, val muted: Boolean, val device: String = "") {
    enum class Route(val label: String) { BLUETOOTH("Bluetooth"), SPEAKER("Speaker"), HEADSET("Headset"), PHONE("Phone") }
}

/** All calls of the phone at one moment. [full] means that they can be held, muted and switched from the car. */
internal data class CallBoard(val calls: List<CarCall> = emptyList(), val sound: CallSound? = null, val full: Boolean = false) {
    val ringing: CarCall? get() = calls.firstOrNull { it.state == CarCall.State.RINGING }
    private val running get() = calls.filter { it.state != CarCall.State.RINGING }
    /** The one that the driver speaks in: a new one first, then the one that is not on hold. */
    val front: CarCall? get() = running.minByOrNull { ORDER.indexOf(it.state) }
    /** The one behind it. */
    val other: CarCall? get() = front?.let { first -> running.firstOrNull { it.id != first.id } }
    val idle get() = calls.isEmpty()
    val canSwap get() = full && front?.state == CarCall.State.ACTIVE && other?.state == CarCall.State.HELD

    companion object {
        private val ORDER = listOf(CarCall.State.DIALING, CarCall.State.ACTIVE, CarCall.State.HELD)
        val EMPTY = CallBoard()
    }
}

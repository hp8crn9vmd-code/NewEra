package com.headswap.desk.reserve

/** One coherent ledger read for both the timer and capacity decision. */
internal data class ReserveSnapshot(val millis: Long, val readable: Boolean, val receiptSpace: Boolean) {
    val seconds: Long get() = millis / 1000
    val canRecharge: Boolean get() = readable && receiptSpace &&
        millis <= (ReservePolicy.CAPACITY_SECONDS - ReservePolicy.REWARD_SECONDS) * 1000
}

internal object ReservePresentation {
    enum class Action(val label: String, val enabled: Boolean) {
        WATCH("Recharge Reserve +12h", true), DISABLE_AUTO("Turn off automatic connection", true),
        CANCEL("Cancel recharge", true), UNAVAILABLE("Recharge Reserve +12h", false)
    }
    data class State(val action: Action, val message: String)

    fun state(snapshot: ReserveSnapshot, reason: ReserveBlock?, busy: Boolean, lastStatus: String): State = when {
        busy -> State(Action.CANCEL, lastStatus)
        !snapshot.readable || !snapshot.receiptSpace -> State(Action.UNAVAILABLE, "Reserve storage unavailable (LEDGER)")
        !snapshot.canRecharge -> State(Action.UNAVAILABLE, ReserveBlock.noSpaceMessage(snapshot.seconds))
        reason == ReserveBlock.AUTO_CONNECT -> State(Action.DISABLE_AUTO, reason.message)
        reason != null -> State(Action.UNAVAILABLE, reason.message)
        else -> State(Action.WATCH, lastStatus)
    }
}

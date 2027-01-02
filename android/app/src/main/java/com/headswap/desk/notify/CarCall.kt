package com.headswap.desk.notify

/** A call of the phone or of a messenger. Who calls is private, as in [Notice]. */
internal data class CarCall(
    val key: String,
    val pkg: String,
    val app: String,
    val who: String,
    val state: State,
    val video: Boolean = false,
    /** When it was answered, as the app counts it. 0: not known. */
    val since: Long = 0,
    val canAnswer: Boolean = false,
    val canEnd: Boolean = false,
    /** The buttons of an app that does not say which of them answers. Their names are its own. */
    val actions: List<String> = emptyList(),
) {
    enum class State { RINGING, RUNNING }
    companion object { const val PHONE = "phone" }
}

/** What an app says about its call. */
internal data class CallFacts(
    val template: String?,
    val category: String?,
    /** Notification.EXTRA_CALL_TYPE: 1 rings, 2 runs, 3 is being screened, 0 is not said. */
    val type: Int = 0,
    val fullScreen: Boolean = false,
    val counts: Boolean = false,
    val ongoing: Boolean = false,
    val actions: Int = 0,
)

internal object CallRules {
    const val STYLE = "android.app.Notification\$CallStyle"
    /** Android names it only from version 14 on (Notification.EXTRA_CALL_TYPE), and sends it before that too. */
    const val TYPE = "android.callType"

    fun isCall(template: String?, category: String?) = template == STYLE || category == "call"

    /** null: it only belongs to a call, for example "3 people are talking". */
    fun state(call: CallFacts): CarCall.State? = when {
        !isCall(call.template, call.category) -> null
        call.type == 1 || call.type == 3 -> CarCall.State.RINGING
        call.type == 2 -> CarCall.State.RUNNING
        // An app without Android's own form for calls. What wants the whole screen of the phone rings.
        call.fullScreen && !call.counts -> CarCall.State.RINGING
        call.ongoing && (call.counts || call.actions > 0) -> CarCall.State.RUNNING
        else -> null
    }

    /**
     * The calls that are shown, a ringing one first. Android knows that the phone rings or talks ([ringing], [talking]) before
     * and without any notification. [phoneApps]: whose notification is about such a call. It may still say that it rings when
     * the call has been taken, and not every phone app offers the buttons as Android's own form for calls does.
     */
    fun shown(told: Collection<CarCall>, ringing: Boolean, talking: Boolean, phoneApps: Set<String>): List<CarCall> {
        val all = told.map { call ->
            if (call.pkg !in phoneApps || !ringing && !talking) return@map call
            val state = if (ringing) call.state else CarCall.State.RUNNING
            call.copy(state = state, canAnswer = state == CarCall.State.RINGING, canEnd = true, actions = emptyList())
        }.toMutableList()
        val ofPhone = all.filter { it.pkg in phoneApps }
        when {
            ringing && ofPhone.none { it.state == CarCall.State.RINGING } ->
                all += CarCall(CarCall.PHONE, "", "Phone", "Phone", CarCall.State.RINGING, canAnswer = true, canEnd = true)
            talking && !ringing && ofPhone.isEmpty() ->
                all += CarCall(CarCall.PHONE, "", "Phone", "Phone", CarCall.State.RUNNING, canEnd = true)
        }
        return all.sortedWith(compareBy<CarCall> { it.state }.thenByDescending { it.since }.thenBy { it.key })
    }

    /** The tap on its card has changed nothing. Somebody else may be calling by now. */
    fun stays(call: CarCall, now: List<CarCall>) = now.any { it.key == call.key && it.who == call.who && it.state == call.state }

    /** 0:07, 12:40, 1:02:03. */
    fun length(millis: Long): String {
        val s = (millis / 1000).coerceAtLeast(0)
        val tail = (s / 60 % 60).toString().padStart(if (s >= 3600) 2 else 1, '0') + ":" + (s % 60).toString().padStart(2, '0')
        return if (s >= 3600) "${s / 3600}:$tail" else tail
    }
}

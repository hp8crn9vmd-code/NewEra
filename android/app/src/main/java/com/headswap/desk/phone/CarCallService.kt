package com.headswap.desk.phone

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.TelecomManager
import android.telecom.VideoProfile

/**
 * Lets the car screen answer, hold, mute and end the calls of the phone. Android binds it beside the phone's own app, which
 * stays the default: only with the app operation MANAGE_ONGOING_CALLS, which comes with the activation, and without claiming
 * to be a call screen of the phone. It keeps no list of calls and writes neither names nor numbers anywhere.
 */
class CarCallService : InCallService() {
    private val callbacks = LinkedHashMap<Call, Call.Callback>()
    private val main = Handler(Looper.getMainLooper())

    override fun onCallAdded(call: Call) {
        val callback = object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) = changed()
            override fun onDetailsChanged(call: Call, details: Call.Details) = changed()
            override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: MutableList<Call>) = changed()
            override fun onParentChanged(call: Call, parent: Call?) = changed()
            override fun onChildrenChanged(call: Call, children: MutableList<Call>) = changed()
        }
        callbacks.put(call, callback)?.let(call::unregisterCallback)
        call.registerCallback(callback, main)
        live = this
        changed()
    }

    override fun onCallRemoved(call: Call) {
        callbacks.remove(call)?.let(call::unregisterCallback)
        changed()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) = changed()

    override fun onUnbind(intent: Intent?): Boolean {
        callbacks.forEach { (call, callback) -> call.unregisterCallback(callback) }
        callbacks.clear()
        if (live === this) live = null
        changed()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (live === this) live = null
        super.onDestroy()
    }

    private fun changed() { listener?.invoke() }

    private fun call(id: Int) = callbacks.keys.firstOrNull { System.identityHashCode(it) == id }

    @Suppress("DEPRECATION")
    private fun board(): CallBoard = CallBoard(callbacks.keys.mapNotNull(::read), callAudioState?.let(::sound), full = true)

    private fun read(call: Call): CarCall? {
        val details = call.details ?: return null
        if (call.parent != null) return null // Its conference stands for it.
        val state = when (details.state) {
            Call.STATE_RINGING, Call.STATE_SIMULATED_RINGING -> CarCall.State.RINGING
            Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT, Call.STATE_PULLING_CALL -> CarCall.State.DIALING
            Call.STATE_ACTIVE -> CarCall.State.ACTIVE
            Call.STATE_HOLDING -> CarCall.State.HELD
            else -> return null
        }
        val conference = details.hasProperty(Call.Details.PROPERTY_CONFERENCE)
        return CarCall(System.identityHashCode(call), state,
            number = details.handle?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty(),
            name = if (conference) "Conference call" else details.contactDisplayName?.takeIf { it.isNotBlank() } ?: details.callerDisplayName.orEmpty(),
            hidden = details.handlePresentation != TelecomManager.PRESENTATION_ALLOWED,
            outgoing = details.callDirection == Call.Details.DIRECTION_OUTGOING,
            since = if (state == CarCall.State.ACTIVE || state == CarCall.State.HELD) details.connectTimeMillis else 0,
            conference = conference,
            canHold = details.can(Call.Details.CAPABILITY_HOLD),
            canMerge = call.conferenceableCalls.isNotEmpty() || details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE))
    }

    @Suppress("DEPRECATION")
    private fun sound(state: CallAudioState): CallSound {
        val choices = ROUTES.filter { (_, mask) -> state.supportedRouteMask and mask != 0 }.map { it.first }
        val route = ROUTES.firstOrNull { it.second == state.route }?.first ?: CallSound.Route.PHONE
        return CallSound(route, choices, state.isMuted, state.activeBluetoothDevice?.let(::name).orEmpty())
    }

    /** Needs the permission for nearby devices. Without it the route is just called Bluetooth. */
    @SuppressLint("MissingPermission")
    private fun name(device: BluetoothDevice): String = runCatching { device.alias ?: device.name }.getOrNull().orEmpty()

    companion object {
        @Suppress("DEPRECATION")
        private val ROUTES = listOf(CallSound.Route.BLUETOOTH to CallAudioState.ROUTE_BLUETOOTH, CallSound.Route.SPEAKER to CallAudioState.ROUTE_SPEAKER,
            CallSound.Route.HEADSET to CallAudioState.ROUTE_WIRED_HEADSET, CallSound.Route.PHONE to CallAudioState.ROUTE_EARPIECE)
        private const val TONE_MS = 180L

        // Android calls a service on the main thread, and the car screen lives there too.
        private var live: CarCallService? = null
        internal var listener: (() -> Unit)? = null

        /** null while Android has not bound the service. */
        internal fun board(): CallBoard? = live?.board()

        internal fun answer(id: Int) { live?.call(id)?.answer(VideoProfile.STATE_AUDIO_ONLY) }
        internal fun decline(id: Int) { live?.call(id)?.reject(false, null) }
        internal fun end(id: Int) { live?.call(id)?.disconnect() }
        internal fun hold(id: Int, held: Boolean) { live?.call(id)?.let { if (held) it.hold() else it.unhold() } }
        internal fun merge(id: Int) {
            val call = live?.call(id) ?: return
            val other = call.conferenceableCalls.firstOrNull()
            if (other != null) call.conference(other) else call.mergeConference()
        }
        internal fun mute(muted: Boolean) { live?.setMuted(muted) }
        @Suppress("DEPRECATION")
        internal fun sound(route: CallSound.Route) { ROUTES.firstOrNull { it.first == route }?.let { live?.setAudioRoute(it.second) } }
        internal fun tone(id: Int, key: Char) {
            val call = live?.call(id) ?: return
            call.playDtmfTone(key)
            live?.main?.postDelayed({ runCatching { call.stopDtmfTone() } }, TONE_MS)
        }

        /** Whether Android lets this service see the calls. The operation has no page in Android's settings. */
        internal fun allowed(context: android.content.Context): Boolean = Build.VERSION.SDK_INT >= 31 && runCatching {
            context.getSystemService(android.app.AppOpsManager::class.java)
                .unsafeCheckOpNoThrow(OPERATION, android.os.Process.myUid(), context.packageName) == android.app.AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
        private const val OPERATION = "android:manage_ongoing_calls"
    }
}

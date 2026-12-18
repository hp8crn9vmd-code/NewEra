package com.headswap.desk

import carlife.phone.protocol.Channel
import carlife.phone.protocol.Msgs
import carlife.phone.protocol.MsgType
import carlife.phone.session.Handshake

// The CarLife protocol itself (framing, messages, protobuf, handshake, head-unit authentication) comes from
// CarLifeProtocolSDK's carlife-engine. These aliases keep HeadSwap's historical short names.
typealias Msg = MsgType
typealias Ch = Channel

/** The scheduler and module producers must enqueue their CMDs in the same order as their state updates. */
internal class SessionModuleStatus(private val sendCmd: (Int, ByteArray?) -> Unit) {
    private val latest = HashMap<Int, Int>()

    @Synchronized fun sendSingle(module: Int, status: Int) {
        latest[module] = status
        sendCmd(MsgType.MODULE_STATUS, Msgs.moduleStatusSingle(module, status))
    }

    @Synchronized fun sendList(huMajor: Int) {
        val cmd = Handshake.moduleStatus(huMajor, latest)
        sendCmd(cmd.type, cmd.body)
    }
}

/** HeadSwap's own video and greeting policy on top of the engine's [Handshake]. */
object HeadSwapHandshake {
    /** randomValue of HU_AUTHEN_REQUEST in the "2.0;<rnd>" form. */
    fun isAuthV2(random: String?) = random != null && random.startsWith("2.0;")

    /** Allowed answer to VIDEO_ENCODER_FRAME_RATE_CHANGE: 3..30 (Baidu VideoMsgHandler.changeFrameRate). */
    fun frameRateChangeAllowed(fps: Int) = fps in 3..30

    const val DEFAULT_FPS = 30

    /** Lowest frame rate applied on FRAME_RATE_CHANGE: below it static content stops refreshing. */
    const val MIN_APPLIED_FPS = 10

    /** fps for INIT_DONE. Auto follows the head unit (1..30, else 30); 15 and 30 are fixed. [huMaxFps] caps weak units. */
    fun chooseFps(setting: com.headswap.desk.aa.FpsSetting, requested: Int, huMaxFps: Int? = null): Int =
        capFps(setting.fixed ?: if (requested in 1..30) requested else DEFAULT_FPS, huMaxFps)

    fun capFps(fps: Int, huMaxFps: Int?): Int = huMaxFps?.let { minOf(fps, it) } ?: fps
}

/** Kept for the transports' error handling: the engine's FrameParser resynchronizes by itself and never throws it. */
class ProtocolDesync(msg: String) : Exception(msg)

fun com.headswap.desk.aa.CarlifeMediaInfo.toEngine() =
    carlife.phone.protocol.MediaInfo(source, song, artist, album, durationSeconds, playlistNum, songId, mode)

fun com.headswap.desk.aa.NaviTurnInfo.toEngine() =
    carlife.phone.protocol.NaviTurn(action, nextTurn, roadName, totalDistance, remainDistance, timeSeconds)

fun com.headswap.desk.aa.NaviField6.toEngine() = carlife.phone.protocol.NaviField6.valueOf(name)

/** Installs the head-unit key built into this APK, once, before the first session. */
object HeadUnitKey {
    @Volatile private var done = false

    @Synchronized fun install() {
        if (done) return
        done = true
        val text = String(java.util.Base64.getDecoder().decode(BuildConfig.HU_AUTH_KEY_BASE64))
        if (text.isBlank()) {
            AppLog.i("CarLife: no head-unit key in this build; RSA challenges stay unanswered, CarLife 2.0 works")
            return
        }
        runCatching { carlife.phone.security.HuAuth.configure(carlife.phone.security.HuAuth.parsePrivateKey(text)) }
            .onSuccess { AppLog.i("CarLife: head-unit key installed") }
            .onFailure { AppLog.i("CarLife: the head-unit key in this build does not parse") }
    }
}

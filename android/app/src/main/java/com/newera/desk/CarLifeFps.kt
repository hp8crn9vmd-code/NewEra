package com.newera.desk

import carlife.phone.protocol.Msgs
import carlife.phone.protocol.MsgType
import carlife.phone.session.Handshake
import carlife.phone.video.VideoPlan
import com.newera.desk.aa.FpsSetting

/**
 * App-side video rate policy on top of the CarLife SDK ([VideoPlan]): the user's FPS setting and the floor this app
 * applies to FRAME_RATE_CHANGE.
 */
object CarLifeFps {
    /** Lowest rate applied on FRAME_RATE_CHANGE: below it the encoder and head unit no longer refresh static content. */
    const val MIN_APPLIED_FPS = 10

    /** fps for INIT_DONE: Auto answers like Baidu ([VideoPlan.chooseFps]); 15 and 30 are fixed. */
    fun chooseFps(setting: FpsSetting, requested: Int, huMaxFps: Int? = null): Int =
        VideoPlan.chooseFps(requested, setting.fixed, huMaxFps)

    /** Per-head-unit fps ceiling (null = none). */
    fun capFps(fps: Int, huMaxFps: Int?): Int = huMaxFps?.let { minOf(fps, it) } ?: fps
}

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

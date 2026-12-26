package com.headswap.desk.aa

/** Where video from AA lands: clean Annex-B without AAP headers. */
interface AaVideoSink {
    /** CODEC_CONFIG: SPS+PPS. */
    fun onCodecConfig(annexB: ByteArray)

    /** DATA: one frame (the 8-byte AAP timestamp removed), ptsUs from that timestamp. */
    fun onFrame(annexB: ByteArray, ptsUs: Long)

    /**
     * The phone asks for VIDEO_FOCUS NATIVE (the "Exit" tile in AA). The caller sends the reply to AA later
     * (AaPeer.sendVideoFocusNative).
     */
    fun onAaNativeFocusRequest() {}
}

/** An AA touch finger: pointer_id and the AA frame coordinates. */
data class TouchPoint(val id: Int, val x: Int, val y: Int)

/** What the bridge needs from the source of the picture. */
interface AaPeer {
    /**
     * A touch with all active fingers; action_index - the position in [points] of the finger that caused
     * POINTER_DOWN/UP.
     */
    fun sendTouch(action: Int, actionIndex: Int, points: List<TouchPoint>)

    /** One finger with id 0. */
    fun sendTouch(action: Int, x: Int, y: Int) = sendTouch(action, 0, listOf(TouchPoint(0, x, y)))

    fun requestKeyFrame()

    /** A key press (Android KeyEvent keycode): down, then up. Ignored by default. */
    fun sendKey(keycode: Int) {}

    /** A knob turn by delta clicks (> 0 clockwise). Ignored by default. */
    fun sendRotary(delta: Int) {}

    /** Microphone PCM16 mono 16 kHz -> phone, while an AA microphone session is open. Ignored by default. */
    fun sendMicPcm(pcm: ByteArray, capturedAtUs: Long) {}

    /** VideoFocusNotification NATIVE (unsolicited = false): the HU left projection. Ignored by default. */
    fun sendVideoFocusNative() {}

    /**
     * AA night mode (the NIGHT sensor): remembered and sent as soon as the phone starts the sensor. Ignored by default.
     */
    fun sendNightMode(night: Boolean) {}
}

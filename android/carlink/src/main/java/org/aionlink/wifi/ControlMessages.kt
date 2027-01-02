package org.aionlink.wifi

import carlinkpro.PhoneCondition
import org.aionlink.iccoa.UCarFrameWriter.varintField

/** What the phone tells the car by itself. The fields are those FT uses successfully in cars. */
object ControlMessages {
    const val SOUND_STARTED = 0
    const val SOUND_PAUSED = 2
    const val SOUND_RESUMED = 3
    private const val SENSOR = 1

    private fun flag(field: Int, value: Boolean) = if (value) varintField(field, 1) else ByteArray(0)

    /** Announces that the phone listens to the driver. */
    fun phoneState(voice: Boolean, phone: PhoneCondition): ByteArray =
        flag(2, phone.locked) + flag(4, voice) + flag(5, phone.lowBattery) + flag(6, phone.hot)

    /** Opens or closes the car's microphone: PCM16, mono, 16 kHz. */
    fun microphone(on: Boolean): ByteArray =
        varintField(1, if (on) 1 else 0) + varintField(2, 16000) + varintField(3, 1) + varintField(4, 2)

    /** The sound of the phone begins, pauses or goes on: AAC, stereo, 48 kHz, inside the picture's stream. */
    fun sound(state: Int): ByteArray {
        val type = "audio/mp4a-latm".toByteArray()
        return varintField(1, 16) + varintField(2, state.toLong()) + varintField(3, 48000) + varintField(4, 2) +
            varintField(5, 2) + byteArrayOf((6 shl 3 or 2).toByte(), type.size.toByte()) + type
    }

    /** The port for the car's sensors. Only they are asked for in cars; for anything else there is no answer. */
    fun port(request: ByteArray): ByteArray? =
        if (request.contentEquals(varintField(1, SENSOR.toLong()))) varintField(1, 1) + varintField(2, SessionControlServer.SENSOR_PORT.toLong()) else null
}

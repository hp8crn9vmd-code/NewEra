package com.headswap.desk.link.carlink

import carlinkpro.sdk.Audio
import carlinkpro.sdk.Output

/** Transport names of a CarLink session. They share a prefix, so shared code can ask one question. */
internal object CarLinkKind {
    const val USB = "carlink-usb"
    const val WIFI = "carlink-wifi"
    fun owns(kind: String?): Boolean = kind == USB || kind == WIFI
}

/** The negotiated stream of one connection. An interface so the session's sending logic is testable without a socket. */
internal interface CarLinkPort {
    val width: Int
    val height: Int
    val fps: Int
    val bitrate: Int
    val audio: Audio
    val active: Boolean
    fun configure(annexB: ByteArray): Boolean
    fun video(annexB: ByteArray, ptsUs: Long, key: Boolean): Boolean
    fun audio(packet: ByteArray, ptsUs: Long): Boolean
}

internal class SdkCarLinkPort(private val output: Output) : CarLinkPort {
    override val width get() = output.format.width
    override val height get() = output.format.height
    override val fps get() = output.format.fps
    override val bitrate get() = output.format.bitrate
    override val audio get() = output.format.audio
    override val active get() = output.active
    override fun configure(annexB: ByteArray) = output.configure(annexB)
    override fun video(annexB: ByteArray, ptsUs: Long, key: Boolean) = output.video(annexB, ptsUs, key)
    override fun audio(packet: ByteArray, ptsUs: Long) = output.audio(packet, ptsUs)
}

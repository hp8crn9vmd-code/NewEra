package com.headswap.desk.link

import com.headswap.desk.diag.ConnectionRecord

/**
 * One connection to a head unit, whatever protocol it speaks (CarLife or CarLink). BridgeService owns exactly one at a
 * time; the desktop, its audio and the phone screen only ever look at this contract.
 */
interface HeadUnitSession {
    /** See [TransportCaps.kind] for CarLife and `CarLinkKind` for CarLink. */
    val transportKind: String

    /** A desktop source restart must never revive a closed session or a lost channel. */
    val outputConnected: Boolean

    /** False when the head unit agreed to no audio: playback then stays on the phone. */
    val acceptsAudio: Boolean

    /** Writes to the head unit completed recently. */
    fun isWritingOutput(): Boolean

    /** No enqueue or capture counter can substitute for successful transport writes. */
    fun canCaptureDesktopAudio(): Boolean = acceptsAudio && isWritingOutput()

    fun healthyDesktopForIdleTimer(): Boolean
    fun hasFreshDesktopVideo(): Boolean

    /** Set when the connection ends, before notifying its owner. */
    val connectionRecord: ConnectionRecord?

    fun start()
    fun close(reason: String)
}

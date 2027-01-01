package com.headswap.desk.dex

import com.headswap.desk.CarLifeState
import com.headswap.desk.aa.AaPrefs
import com.headswap.desk.aa.DesktopEncoderSupport
import com.headswap.desk.aa.DesktopVideoSelection
import com.headswap.desk.aa.HeadUnitScreen
import com.headswap.desk.aa.InterfaceSize
import com.headswap.desk.aa.VideoGeometry
import java.util.concurrent.ConcurrentHashMap

/**
 * What the car screen gets, in numbers: now, while it is connected, or the next time with the car that was connected last.
 * It asks the same rules as a connection does, so the settings cannot say one thing and the car show another.
 */
internal class CarScreen private constructor(private val prefs: DexPrefs, private val mode: VideoGeometry,
    /** What the head unit said about itself. null: no car was connected yet, or it asked for nothing in particular. */
    val seen: HeadUnitScreen?, val running: Boolean) {
    val width get() = mode.outW
    val height get() = mode.outH
    /** The density of the car screen: the number behind the size of text and buttons. */
    val dpi: Int get() = prefs.desktopVideoSelection().densityFor(mode)
    fun dpi(size: InterfaceSize): Int = DesktopVideoSelection(prefs.desktopResolution, 0, prefs.customDesktopWidth, prefs.customDesktopHeight, size).densityFor(mode)

    companion object {
        private val encoded = ConcurrentHashMap<Long, Boolean>()
        /** Asking the phone takes a moment and the answer never changes. */
        private fun encodes(width: Int, height: Int): Boolean =
            encoded.getOrPut(width.toLong() shl 32 or height.toLong()) { DesktopEncoderSupport.encodes(width, height) }

        fun of(prefs: DexPrefs, aa: AaPrefs): CarScreen {
            val seen = aa.lastHeadUnit?.let { aa.screens.of(it.channel) }
            CarLifeState.videoMode?.takeIf { CarLifeState.running }?.let { return CarScreen(prefs, it, seen, true) }
            return chosen(prefs, aa)
        }

        /** What the settings ask for, also while the car still shows something else. */
        fun chosen(prefs: DexPrefs, aa: AaPrefs): CarScreen {
            val channel = aa.lastHeadUnit?.channel
            val seen = aa.lastHeadUnit?.let { aa.screens.of(channel) }
            val car = aa.cars.of(channel).inUse(channel)?.settings?.picture
            return CarScreen(prefs, prefs.desktopVideoSelection().resolve(seen?.width ?: 0, seen?.height ?: 0, car, seen, ::encodes), seen, false)
        }
    }
}

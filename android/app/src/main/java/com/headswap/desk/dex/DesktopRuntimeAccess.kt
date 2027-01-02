package com.headswap.desk.dex

import android.os.IBinder
import android.view.InputEvent
import android.view.KeyEvent
import android.view.Surface

/** The lease owner is shared; platform access stays separate for shell and a registered app process. */
internal interface DesktopRuntimeAccess {
    fun createDisplay(surface: Surface, width: Int, height: Int, density: Int, mode: Int,
        producerLifetime: IBinder, sessionToken: IBinder): OwnedDesktopDisplay
    fun createChildDisplay(parent: OwnedDesktopDisplay, name: String, surface: Surface,
        width: Int, height: Int, density: Int): OwnedDesktopDisplay
    fun inject(event: InputEvent, id: Int, actionButton: Int = 0)
    /** True when the app in front there has dealt with the key. May take long, so never on the display thread. */
    fun injectAndWait(key: KeyEvent, id: Int): Boolean = unsupported()
    fun childTaskState(id: Int, packageName: String): Int
    fun childImeVisibilityQuery(id: Int): () -> Boolean?
    /** Capture backend ownership on the display thread; query Android on a separate worker. */
    fun childTaskQuery(id: Int, packageName: String): () -> Int = { childTaskState(id, packageName) }
    /** [FrontTask] of an owned child display. null means unknown. */
    fun childFrontQuery(id: Int): () -> Array<String>? = { null }
    /** Encoded [com.headswap.desk.voice.ScreenField]s of the app in front on an owned child display. null means unknown. */
    fun childFieldsQuery(id: Int): () -> IntArray? = { null }
    /** Encoded [com.headswap.desk.voice.CarKeyboard] of an owned child display. null means unknown. */
    fun childKeyboardQuery(id: Int): () -> IntArray? = { null }
    /** Ends the app in front on an owned child display. Returns its package, or null if nothing was closed. */
    fun childClose(id: Int): () -> String? = { null }
    fun registerParentDisplay(id: Int, token: IBinder, width: Int, height: Int) {}
    fun registerChildDisplay(parentId: Int, id: Int, token: IBinder, width: Int, height: Int, fullscreen: Boolean) {}
    fun resizeRegisteredDisplay(id: Int, token: IBinder, width: Int, height: Int) {}
    fun unregisterDisplay(id: Int, token: IBinder) {}
    fun eligible(id: Int): Boolean = false
    fun launchDesktop(mode: Int, id: Int): Unit = unsupported()
    fun launchChild(parentId: Int, id: Int, packageName: String, className: String, desktopPane: Boolean): Unit = unsupported()
    fun setPhonePanelOff(parentId: Int, off: Boolean): Unit = unsupported()
    fun primaryPanelState(): Int = unsupported()
    fun phoneUnlocked(): Boolean = unsupported()
    fun newPanelWakeLock(): DexWakeLease = unsupported()
    fun internalPanelToken(): IBinder = unsupported()
    fun setPanelPower(token: IBinder, on: Boolean): Unit = unsupported()

    private fun unsupported(): Nothing = throw UnsupportedOperationException("Operation unavailable for the selected desktop service")
}

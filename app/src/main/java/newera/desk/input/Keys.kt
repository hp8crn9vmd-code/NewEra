package newera.desk.input

import carlife.phone.protocol.HardKey

/** What a head-unit hard key does on the desktop. */
sealed interface KeyAction {
    data object ShowDesktop : KeyAction
    data class Inject(val androidKeyCode: Int) : KeyAction
}

object Keys {
    /** HOME and MAIN bring the desktop back; volume and source keys stay with the head unit. */
    fun map(code: Int): KeyAction? = when (code) {
        HardKey.HOME, HardKey.MAIN -> KeyAction.ShowDesktop
        // The rotary knob moves the standard Android focus.
        HardKey.SELECTOR_NEXT -> KeyAction.Inject(KEYCODE_DPAD_DOWN)
        HardKey.SELECTOR_PREVIOUS -> KeyAction.Inject(KEYCODE_DPAD_UP)
        else -> HardKey.toAndroidKeyCode(code)?.takeIf { it != KEYCODE_HOME }?.let { KeyAction.Inject(it) }
    }

    private const val KEYCODE_HOME = 3
    private const val KEYCODE_DPAD_UP = 19
    private const val KEYCODE_DPAD_DOWN = 20
}

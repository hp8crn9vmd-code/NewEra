package com.headswap.desk.qa

import android.app.UiAutomation
import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.SystemClock

/**
 * Gives the phone other system colours, as Android does by itself with every other wallpaper. Many phones change the
 * wallpaper of the lock screen each time they are locked. Android then starts every page again that does not say it can
 * go on. Only root may do it from outside, which this kind of emulator allows.
 */
internal object PhoneColors {
    private const val NAME = "newera_qa_colours"

    /** Returns when the apps have the new colour. */
    fun change(ui: UiAutomation, context: Context) {
        val before = colour(context)
        val next = if (before == FIRST) SECOND else FIRST
        shell(ui, "su 0 cmd overlay fabricate --target android --name $NAME android:color/system_accent1_500 0x1c 0x${Integer.toHexString(next)}")
        shell(ui, "su 0 cmd overlay enable --user 0 com.android.shell:$NAME")
        val until = SystemClock.elapsedRealtime() + 10_000
        while (colour(context) != next) {
            check(SystemClock.elapsedRealtime() < until) { "Android did not take the colour: ${Integer.toHexString(colour(context))} instead of ${Integer.toHexString(next)}; " +
                shell(ui, "cmd overlay list --user 0").lineSequence().filter { NAME in it }.joinToString() }
            SystemClock.sleep(50)
        }
    }

    fun restore(ui: UiAutomation) { shell(ui, "su 0 cmd overlay disable --user 0 com.android.shell:$NAME") }

    private fun colour(context: Context) = context.getColor(android.R.color.system_accent1_500)
    private fun shell(ui: UiAutomation, command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { it.readBytes().decodeToString() }

    private const val FIRST = 0xff2266ff.toInt()
    private const val SECOND = 0xffff6622.toInt()
}

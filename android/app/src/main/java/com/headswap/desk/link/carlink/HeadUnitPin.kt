package com.headswap.desk.link.carlink

import android.app.Activity
import android.text.InputType
import android.view.WindowManager
import com.headswap.desk.dex.DesktopSetupViews
import com.newera.launcher.ui.Sheet

/** Asks for the PIN a CarLink head unit shows. The field is hidden from screenshots and never saved. */
internal object HeadUnitPin {
    @Suppress("DEPRECATION") // SOFT_INPUT_ADJUST_RESIZE: Android 13 and 14 need it to keep the buttons above the keyboard
    fun ask(activity: Activity, ui: DesktopSetupViews, title: String, message: String, /** Over Wi-Fi it always has six digits. */ wireless: Boolean,
        cancelled: () -> Unit, use: (String) -> Unit): Sheet {
        val input = ui.field("PIN").apply {
            isSaveEnabled = false
            inputType = if (wireless) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val box = ui.dialogColumn().apply { addView(input) }
        val dialog = Sheet.Builder(activity).setTitle(title).setMessage(message).setView(box)
            .setNegativeButton("Cancel") { _, _ -> cancelled() }.setOnCancelListener { cancelled() }
            .setPositiveButton("Connect", null).create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.setOnShowListener {
            input.requestFocus()
            dialog.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                val pin = input.text.toString().trim()
                if (pin.isEmpty()) input.error = "Enter the PIN"
                else if (wireless && !accepts(pin)) input.error = "The PIN has six digits"
                else { input.text.clear(); dialog.dismiss(); use(pin) }
            }
        }
        dialog.show()
        return dialog
    }

    fun accepts(pin: String) = pin.length == 6 && pin.all { it in '0'..'9' }
}

package com.headswap.desk.link.carlink

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText
import com.headswap.desk.dex.DesktopSetupViews

/** Asks for the PIN a CarLink head unit shows. The field is hidden from screenshots and never saved. */
internal object HeadUnitPin {
    fun ask(activity: Activity, ui: DesktopSetupViews, title: String, message: String,
        cancelled: () -> Unit, use: (String) -> Unit): AlertDialog {
        val input = EditText(activity).apply {
            hint = "PIN"
            setSingleLine(true)
            isSaveEnabled = false
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val box = ui.column().apply { setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0); addView(input) }
        val dialog = AlertDialog.Builder(activity).setTitle(title).setMessage(message).setView(box)
            .setNegativeButton("Cancel") { _, _ -> cancelled() }.setOnCancelListener { cancelled() }
            .setPositiveButton("Connect", null).create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.setOnShowListener {
            input.requestFocus()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val pin = input.text.toString().trim()
                if (pin.isEmpty()) input.error = "Enter the PIN"
                else { input.text.clear(); dialog.dismiss(); use(pin) }
            }
        }
        dialog.show()
        return dialog
    }
}

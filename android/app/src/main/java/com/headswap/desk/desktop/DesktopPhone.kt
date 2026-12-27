package com.headswap.desk.desktop

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.headswap.desk.PhoneCalls
import com.headswap.desk.aa.CallStateSource
import com.headswap.desk.ui.InterfaceDesign
import com.newera.launcher.core.Palette
import com.newera.launcher.ui.Sheet
import com.newera.launcher.ui.Ui

/** Projected controls for the phone's existing Android Telecom calls. */
internal class DesktopPhone(
    private val activity: Activity,
    private val mayShow: () -> Boolean,
    private val showSheet: (Sheet) -> Sheet
) {
    private val calls = PhoneCalls(activity)
    private val projectionColors = Palette.DARK.forProjection()
    private var observing = false
    private var state = CallStateSource.IDLE
    private var number = ""
    var dialog: Sheet? = null
        private set

    fun start() {
        if (observing) return
        observing = calls.start listener@{ next ->
            if (state == next) return@listener
            val wasShowing = dialog?.isShowing == true
            state = next
            if (next != CallStateSource.IDLE) number = ""
            if (next == CallStateSource.IDLE) dialog?.dismiss()
            else if (wasShowing || next == CallStateSource.RINGING) open()
        }
    }

    fun stop() {
        calls.stop()
        observing = false
        state = CallStateSource.IDLE
        dialog?.dismiss()
        dialog = null
        number = ""
    }

    fun showIfRinging() {
        if (state == CallStateSource.RINGING && dialog?.isShowing != true) open()
    }

    fun open() {
        if (!mayShow()) return
        start()
        dialog?.dismiss()
        val telecom = activity.getSystemService(TelecomManager::class.java)
        val builder = Sheet.Builder(activity).setNegativeButton("Close", null)
        dialog = showSheet(when (state) {
            CallStateSource.RINGING -> builder.setTitle("Incoming call")
                .setView(callActions(telecom, "Answer", "Decline"))
            CallStateSource.OFFHOOK -> builder.setTitle("Call in progress")
                .setView(callActions(telecom, null, "End call"))
            else -> builder.setTitle("Phone").setView(dialPad(telecom))
        }.create())
    }

    private fun column() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        setPadding(dp(8), 0, dp(8), 0)
    }

    private fun message(text: String, size: Float = 18f) = TextView(activity).apply {
        this.text = text
        textSize = size
        setTextColor(projectionColors.textMuted())
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(8), dp(8), dp(8))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private fun row(container: LinearLayout) = LinearLayout(activity).also {
        container.addView(it, LinearLayout.LayoutParams(-1, -2))
    }

    private fun button(row: LinearLayout, label: String, color: Int? = null, action: () -> Unit) =
        Button(activity).apply {
            text = label
            isAllCaps = false
            textSize = 21f
            typeface = Ui.font(activity, true)
            minHeight = dp(InterfaceDesign.CAR_TARGET_DP)
            if (color == null) {
                backgroundTintList = null
                background = Ui.projectionButton(activity, projectionColors, 16f)
                foreground = Ui.focusRing(activity, 16f, projectionColors)
                stateListAnimator = null
                setTextColor(ColorStateList(
                    arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                    intArrayOf(projectionColors.textMuted(), projectionColors.text())))
            } else {
                backgroundTintList = ColorStateList.valueOf(color)
            }
            setOnClickListener { if (mayShow()) action() }
            row.addView(this, LinearLayout.LayoutParams(0, -2, 1f).apply {
                setMargins(dp(4), dp(3), dp(4), dp(3))
            })
        }

    @SuppressLint("MissingPermission")
    private fun dialPad(telecom: TelecomManager?) = column().apply {
        val missing = !has(Manifest.permission.CALL_PHONE) || !has(Manifest.permission.READ_PHONE_STATE)
        if (telecom == null || missing) {
            addView(message(if (telecom == null) "Calling is unavailable on this device." else PERMISSION_HELP))
            return@apply
        }
        val display = message(number.ifEmpty { "Enter a phone number" }, 26f).apply {
            textDirection = View.TEXT_DIRECTION_LTR
            setTextColor(projectionColors.text())
        }
        val feedback = message("").apply { visibility = View.GONE }
        // Landscape receivers can fit the number and the call action next to the keypad.
        val wide = activity.resources.configuration.screenWidthDp >= 620
        val callColumn = if (wide) column().apply { gravity = Gravity.CENTER_VERTICAL } else this
        val keypad = if (wide) column().also {
            val columns = row(this)
            columns.addView(callColumn, LinearLayout.LayoutParams(0, -1, 1f))
            columns.addView(it, LinearLayout.LayoutParams(0, -2, 1.4f))
        } else this
        callColumn.addView(display)
        val keys = ArrayList<Button>()
        lateinit var dial: Button
        var waiting = false
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "+", "0", "⌫").chunked(3).forEach { digits ->
            val line = row(keypad)
            digits.forEach { key ->
                val control = button(line, key) {
                    number = when {
                        key == "⌫" -> number.dropLast(1)
                        key == "+" -> number.ifEmpty { "+" }
                        number.length < MAX_NUMBER_LENGTH -> number + key
                        else -> number
                    }
                    display.text = number.ifEmpty { "Enter a phone number" }
                    feedback.visibility = View.GONE
                    dial.isEnabled = number.any(Char::isDigit)
                }
                control.contentDescription = when (key) {
                    "⌫" -> "Delete last digit"
                    "+" -> "International prefix"
                    else -> key
                }
                keys += control
            }
        }
        callColumn.addView(feedback)
        dial = button(row(callColumn), "Call", InterfaceDesign.ACCENT) {
            if (waiting || state != CallStateSource.IDLE || number.none(Char::isDigit)) return@button
            val placed = has(Manifest.permission.CALL_PHONE) && runCatching {
                telecom.placeCall(Uri.fromParts("tel", number, null), Bundle())
            }.isSuccess
            feedback.visibility = View.VISIBLE
            if (placed) {
                waiting = true
                dial.isEnabled = false
                keys.forEach { it.isEnabled = false }
                feedback.text = "Calling…"
                // The system can ask for a SIM on the handset. Keep the entered digits if no call starts.
                dial.postDelayed({
                    if (dial.isAttachedToWindow) {
                        waiting = false
                        keys.forEach { it.isEnabled = true }
                        dial.isEnabled = true
                        feedback.text = "Check your phone to continue the call."
                    }
                }, 8_000L)
            } else {
                feedback.text = "Couldn't start the call. Check calling permissions on your phone."
            }
        }.apply {
            setTextColor(InterfaceDesign.foreground(InterfaceDesign.ACCENT))
            isEnabled = number.any(Char::isDigit)
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun callActions(telecom: TelecomManager?, accept: String?, end: String) = column().apply {
        val audio = activity.getSystemService(AudioManager::class.java)
        val bluetooth = audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            ?.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO } == true
        val feedback = message(if (bluetooth) "Bluetooth hands-free available"
            else "For car speakers and microphone, connect Bluetooth Phone calls.")
        addView(feedback)
        if (telecom == null || !has(Manifest.permission.ANSWER_PHONE_CALLS)) {
            addView(message(PERMISSION_HELP))
            return@apply
        }
        val actions = row(this)
        accept?.let { label ->
            val fill = Palette.SUCCESS_FILL
            button(actions, label, fill) {
                if (state != CallStateSource.RINGING) return@button
                val accepted = has(Manifest.permission.ANSWER_PHONE_CALLS) &&
                    runCatching { telecom.acceptRingingCall() }.isSuccess
                if (!accepted) feedback.text = "Couldn't answer here. Use the phone or the car's call controls."
            }.setTextColor(InterfaceDesign.foreground(fill))
        }
        button(actions, end, InterfaceDesign.DANGER_FILL) {
            if (state == CallStateSource.IDLE) return@button
            val ended = has(Manifest.permission.ANSWER_PHONE_CALLS) &&
                runCatching { telecom.endCall() }.getOrDefault(false)
            if (!ended) feedback.text = "Couldn't end the call here. Use the phone or the car's call controls."
        }.setTextColor(InterfaceDesign.foreground(InterfaceDesign.DANGER_FILL))
    }

    private fun has(permission: String) = activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density + .5f).toInt()

    companion object {
        const val PERMISSIONS_CHANGED = "com.newera.app.PHONE_PERMISSIONS_CHANGED"
        val permissions = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE,
            Manifest.permission.ANSWER_PHONE_CALLS)
        private const val PERMISSION_HELP = "On your phone, open NewEra → Settings → Sound → Phone call permissions."
        private const val MAX_NUMBER_LENGTH = 24
    }
}

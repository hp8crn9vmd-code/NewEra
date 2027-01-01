package com.headswap.desk.dex

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo

/** Black, and only a double tap wakes it: a hand that brushes the phone doesn't. */
internal class PhoneCurtainView(context: Context, description: String, private val wakeLabel: String, private val wake: () -> Unit) : View(context) {
    private val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(event: MotionEvent): Boolean = true
        override fun onDoubleTap(event: MotionEvent): Boolean = true
        override fun onDoubleTapEvent(event: MotionEvent): Boolean {
            // Keep the curtain as touch target until the second finger is up.
            if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
            return true
        }
    })

    init {
        setBackgroundColor(Color.BLACK)
        isClickable = true
        isFocusableInTouchMode = true
        // After a key press Android marks what has the focus: a veil of 12 % white over the whole black page.
        defaultFocusHighlightEnabled = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = description
    }

    @SuppressLint("ClickableViewAccessibility") // Physical single taps are intentionally swallowed; accessibility ACTION_CLICK still works.
    override fun onTouchEvent(event: MotionEvent): Boolean { detector.onTouchEvent(event); return true }

    override fun performClick(): Boolean {
        super.performClick()
        wake()
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, wakeLabel))
    }
}

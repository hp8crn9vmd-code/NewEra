package com.headswap.desk.phone

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.headswap.desk.R
import com.headswap.desk.ui.InterfaceDesign
import com.newera.launcher.ui.Ui

/** Who is at the other end, in the words of the contacts. */
internal class Caller(val title: String, val detail: String, val kind: String, val person: Person?, val conference: Boolean = false)

/** What the buttons of a call do. */
internal interface CallActions {
    fun caller(call: CarCall): Caller
    fun answer(call: CarCall)
    fun decline(call: CarCall)
    fun end(call: CarCall)
    fun hold(call: CarCall, held: Boolean)
    fun swap()
    fun merge(call: CarCall)
    fun mute(muted: Boolean)
    fun chooseSound()
    fun tone(call: CarCall, key: Char)
    fun addCall()
    fun openCall()
    fun turnOnBluetooth()
}

/** How long the two have been speaking, or what is happening instead. */
private fun status(call: CarCall): String = when (call.state) {
    CarCall.State.RINGING -> "Incoming call"
    CarCall.State.DIALING -> "Calling…"
    CarCall.State.HELD -> "On hold"
    CarCall.State.ACTIVE -> if (call.since > 0) PhoneText.duration((System.currentTimeMillis() - call.since).coerceAtLeast(0) / 1000) else "In a call"
}

/** Writes the running time once a second, and only while it can be seen. */
private class Clock(private val view: TextView) {
    private var call: CarCall? = null
    private val tick = object : Runnable {
        override fun run() {
            val running = call ?: return
            view.text = status(running)
            if (running.state == CarCall.State.ACTIVE && running.since > 0 && view.isShown)
                view.postDelayed(this, 1000 - Math.floorMod(System.currentTimeMillis() - running.since, 1000L) + 5)
        }
    }
    fun show(next: CarCall?) { view.removeCallbacks(tick); call = next; tick.run() }
}

/** The page of a call: who it is, how long, and everything that can be done. */
@SuppressLint("ViewConstructor")
internal class CallPage(context: Context, private val look: PhoneLook, private val data: PhoneData, private val act: CallActions, arabic: Boolean) : FrameLayout(context) {
    private val portrait = Portrait(context, look)
    private val name = look.text(30f, strong = true).apply { gravity = Gravity.CENTER; maxLines = 2 }
    private val detail = look.text(18f, color = look.colors.textMuted()).apply { gravity = Gravity.CENTER }
    private val time = look.text(22f, strong = true, color = look.colors.accent()).apply { gravity = Gravity.CENTER; fontFeatureSettings = "tnum" }
    private val clock = Clock(time)
    private val other = look.text(17f, strong = true).apply {
        gravity = Gravity.CENTER
        background = look.glass()
        setPadding(look.dp(18), 0, look.dp(18), 0)
    }
    /** Without hands-free nobody hears this call in the car, so it is said where the driver looks. */
    private val noteText = look.text(15.5f, color = look.colors.textMuted()).apply { maxLines = 2; gravity = Gravity.CENTER }
    private val bluetooth = look.action(R.drawable.ic_bluetooth, "Turn on Bluetooth", look.colors.surfaceHigh(), 17f) { act.turnOnBluetooth() }
    private val who = look.column().apply {
        gravity = Gravity.CENTER
        addView(other, LinearLayout.LayoutParams(-1, look.dp(50)).apply { bottomMargin = look.dp(12) })
        addView(portrait, LinearLayout.LayoutParams(look.dp(120), look.dp(120)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = look.dp(14) })
        addView(name, LinearLayout.LayoutParams(-1, -2))
        addView(detail, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(8) })
        addView(time, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(10) })
        addView(noteText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(12) })
        addView(bluetooth, LinearLayout.LayoutParams(-2, look.dp(56)).apply { topMargin = look.dp(10); gravity = Gravity.CENTER_HORIZONTAL })
    }

    private inner class Control(icon: Int, label: String, private val action: () -> Unit) {
        private val picture = look.picture(icon)
        private val word = look.text(15.5f, strong = true).apply { gravity = Gravity.CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        val view = look.column().apply {
            gravity = Gravity.CENTER
            isFocusable = true
            foreground = look.ring()
            setPadding(look.dp(6), 0, look.dp(6), 0)
            addView(picture, LinearLayout.LayoutParams(look.dp(28), look.dp(28)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            addView(word, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(7) })
            Ui.asButton(this, null)
            setOnClickListener { action() }
        }
        init { show(icon, label, false) }
        fun show(icon: Int, label: String, on: Boolean) {
            val ink = if (on) InterfaceDesign.foreground(look.colors.accent()) else look.colors.text()
            picture.setImageResource(icon)
            picture.imageTintList = android.content.res.ColorStateList.valueOf(ink)
            word.text = label
            word.setTextColor(ink)
            view.contentDescription = label
            view.isSelected = on
            view.background = if (on) look.surface(look.colors.accent()) else look.pressableGlass()
        }
    }

    private var board = CallBoard.EMPTY
    private val muteControl = Control(R.drawable.phone_mute, "Mute") { act.mute(board.sound?.muted != true) }
    private val keysControl = Control(R.drawable.phone_keypad, "Keypad") { keypad(true) }
    private val soundControl = Control(R.drawable.phone_speaker, "Sound") { act.chooseSound() }
    private val holdControl = Control(com.newera.launcher.R.drawable.nl_pause, "Hold") { board.front?.let { act.hold(it, it.state != CarCall.State.HELD) } }
    private val addControl = Control(R.drawable.ic_plus, "Add call") { act.addCall() }
    private val mergeControl = Control(R.drawable.phone_merge, "Merge") { board.front?.let(act::merge) }
    private val swapControl = Control(R.drawable.phone_swap, "Swap") { act.swap() }
    private val controls = Tiles(listOf(muteControl, keysControl, soundControl, holdControl, addControl, swapControl, mergeControl).map { it.view })

    private val typed = look.text(24f, strong = true).apply { gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_LTR; ellipsize = android.text.TextUtils.TruncateAt.START }
    private val keys = KeypadView(context, look, arabic, { key -> board.front?.let { typed.append(key.toString()); act.tone(it, key) } }) { _, _ -> false }
    private val keyPage = look.column().apply {
        addView(look.row().apply {
            addView(look.button(com.newera.launcher.R.drawable.nl_back, "Hide the keypad", 16) { keypad(false) }, LinearLayout.LayoutParams(look.dp(60), look.dp(56)))
            addView(typed, LinearLayout.LayoutParams(0, -2, 1f))
            addView(View(context), LinearLayout.LayoutParams(look.dp(60), 1))
        }, LinearLayout.LayoutParams(-1, look.dp(56)))
        addView(keys, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = look.dp(6) })
        shown(false)
    }
    private val end = look.action(R.drawable.phone_end, "End call", PhoneLook.END, 21f) { board.front?.let(act::end) }
    private val does = look.column().apply {
        gravity = Gravity.CENTER
        addView(controls, LinearLayout.LayoutParams(-1, -2))
        addView(keyPage, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(end, LinearLayout.LayoutParams(-1, look.dp(InterfaceDesign.CAR_TARGET_DP)).apply { topMargin = look.dp(14) })
    }
    private val panes = look.row().apply { gravity = Gravity.CENTER; addView(who); addView(does) }
    private var keysOpen = false

    init {
        setBackgroundColor(look.colors.bg())
        isClickable = true
        isFocusableInTouchMode = true
        addView(panes, LayoutParams(-1, -1))
        addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB -> if (r - l != oldR - oldL || b - t != oldB - oldT) post(::arrange) }
        arrange()
    }

    private fun arrange() {
        val width = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val height = height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val wide = width > height
        val low = look.dpOf(height) < if (wide) 400 else 620
        val edge = look.dp(if (low) 12 else 24)
        panes.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        panes.setPadding(edge, edge, edge, edge)
        who.layoutParams = if (wide) LinearLayout.LayoutParams(0, -1, 1f) else LinearLayout.LayoutParams(-1, if (keysOpen) -2 else 0, if (keysOpen) 0f else 1f)
        does.layoutParams = if (wide) LinearLayout.LayoutParams(0, if (keysOpen) -1 else -2, 1.15f).apply { marginStart = look.dp(20) }
            else LinearLayout.LayoutParams(-1, if (keysOpen) 0 else -2, if (keysOpen) 1f else 0f).apply { topMargin = look.dp(12) }
        val size = look.dp(if (!wide && keysOpen) 0 else if (low) 84 else 128)
        (portrait.layoutParams as LinearLayout.LayoutParams).apply { this.width = size; this.height = size }
        portrait.shown(size > 0)
        name.textSize = if (low) 25f else 32f
        who.requestLayout()
    }

    private fun keypad(open: Boolean) {
        keysOpen = open
        if (open) typed.text = ""
        show(board, handsFree)
        arrange()
    }
    /** True if there was something open on this page. */
    fun back(): Boolean = keysOpen.also { if (it) keypad(false) }

    private var handsFree = HandsFree.Status(HandsFree.State.CONNECTED)

    fun show(next: CallBoard, handsFree: HandsFree.Status) {
        this.handsFree = handsFree
        board = next
        val front = next.front ?: return
        val caller = act.caller(front)
        name.text = caller.title
        detail.text = caller.detail
        detail.shown(caller.detail.isNotEmpty())
        portrait.show(caller.person?.name.orEmpty(), data.photo(caller.person?.photo) { show(board, this.handsFree) }, caller.conference)
        time.setTextColor(look.colors.accent())
        clock.show(front)
        val full = next.full
        if (!full) keysOpen = false
        keyPage.shown(keysOpen)
        controls.shown(full && !keysOpen)
        end.shown(true)
        val behind = next.other
        other.shown(behind != null && !keysOpen)
        other.text = behind?.let { "${act.caller(it).title}  ·  ${status(it)}" }
        if (full) {
            val muted = next.sound?.muted == true
            muteControl.show(if (muted) R.drawable.phone_mute else com.newera.launcher.R.drawable.nl_mic, if (muted) "Muted" else "Mute", muted)
            val route = next.sound?.route
            soundControl.show(if (route == CallSound.Route.BLUETOOTH) R.drawable.ic_bluetooth else if (route == CallSound.Route.PHONE) R.drawable.ic_phone_device else R.drawable.phone_speaker,
                route?.label ?: "Sound", false)
            val held = front.state == CarCall.State.HELD
            holdControl.show(if (held) com.newera.launcher.R.drawable.nl_play else com.newera.launcher.R.drawable.nl_pause, if (held) "Resume" else "Hold", held)
            holdControl.view.shown(front.canHold && behind == null)
            addControl.view.shown(behind == null)
            swapControl.view.shown(next.canSwap)
            mergeControl.view.shown(behind != null && front.canMerge)
            val talking = front.state == CarCall.State.ACTIVE
            keysControl.view.isEnabled = front.state != CarCall.State.HELD
            keysControl.view.alpha = if (keysControl.view.isEnabled) 1f else .45f
            holdControl.view.isEnabled = talking || held
            holdControl.view.alpha = if (holdControl.view.isEnabled) 1f else .45f
        }
        val alone = handsFree.state == HandsFree.State.OFF || handsFree.state == HandsFree.State.ALONE
        val text = when {
            keysOpen -> ""
            alone -> if (handsFree.state == HandsFree.State.OFF) "This call is heard on the phone only" else "This call is heard on the phone only. Connect your car under Bluetooth"
            !full -> "Mute, hold and keypad come with the next activation"
            else -> ""
        }
        noteText.text = text
        noteText.shown(text.isNotEmpty())
        bluetooth.shown(!keysOpen && handsFree.state == HandsFree.State.OFF)
        controls.requestLayout()
        end.contentDescription = "End call with ${caller.title}"
    }

    /** The last picture of a call, so that the end does not look like a mistake. */
    fun showEnded() {
        keysOpen = false
        clock.show(null)
        time.text = "Call ended"
        time.setTextColor(look.colors.textMuted())
        for (view in listOf<View>(controls, keyPage, noteText, bluetooth, other, end)) view.shown(false)
        arrange()
    }

    /** Equal tiles, three beside each other, or as many as there are. */
    private inner class Tiles(private val views: List<View>) : ViewGroup(context) {
        init { layoutDirection = LAYOUT_DIRECTION_LTR; views.forEach(::addView) }
        private val gap = look.dp(10)
        private fun each(action: (View, Int, Int) -> Unit): Int {
            val shown = views.filter { it.visibility != GONE }
            shown.forEachIndexed { index, view -> action(view, index % 3, index / 3) }
            return (shown.size + 2) / 3
        }
        private fun tile() = look.dp(if (look.dpOf(this@CallPage.height) in 1..379) 72 else 88)
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val width = MeasureSpec.getSize(widthSpec)
            val w = MeasureSpec.makeMeasureSpec(((width - 2 * gap) / 3).coerceAtLeast(1), MeasureSpec.EXACTLY)
            val rows = each { view, _, _ -> view.measure(w, MeasureSpec.makeMeasureSpec(tile(), MeasureSpec.EXACTLY)) }
            setMeasuredDimension(width, rows * tile() + (rows - 1).coerceAtLeast(0) * gap)
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            each { view, column, row ->
                val x = column * (view.measuredWidth + gap); val y = row * (tile() + gap)
                view.layout(x, y, x + view.measuredWidth, y + view.measuredHeight)
            }
        }
    }
}

/** Somebody calls: a card above the map, which stays in sight. */
@SuppressLint("ViewConstructor")
internal class IncomingCard(context: Context, private val look: PhoneLook, private val data: PhoneData, private val act: CallActions) : LinearLayout(context) {
    private var call: CarCall? = null
    private val portrait = Portrait(context, look)
    private val name = look.text(24f, strong = true)
    private val detail = look.text(16f, color = look.colors.textMuted())
    private val decline = look.action(R.drawable.phone_end, "Decline", PhoneLook.END) { call?.let(act::decline) }
    private val answer = look.action(R.drawable.phone_answer, "Answer", PhoneLook.ANSWER) { call?.let(act::answer) }
    private val who = look.row().apply {
        addView(portrait, LayoutParams(look.dp(64), look.dp(64)))
        addView(look.column().apply {
            addView(name, LayoutParams(-1, -2))
            addView(detail, LayoutParams(-1, -2).apply { topMargin = look.dp(6) })
        }, LayoutParams(0, -2, 1f).apply { marginStart = look.dp(14); marginEnd = look.dp(8) })
    }
    private val decide = look.row().apply {
        addView(decline, LayoutParams(0, look.dp(InterfaceDesign.CAR_TARGET_DP), 1f))
        addView(answer, LayoutParams(0, look.dp(InterfaceDesign.CAR_TARGET_DP), 1f).apply { marginStart = look.dp(10) })
    }

    init {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        background = look.raised(26f, Ui.projectionPanel(context, look.colors, 26f, look.colors.accent()).apply { setLight(.06f, .5f) })
        setPadding(look.dp(14), look.dp(14), look.dp(14), look.dp(14))
        isClickable = true
        translationZ = look.dp(12).toFloat()
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE
        addView(who); addView(decide)
    }

    fun show(next: CarCall, room: Int) {
        call = next
        val caller = act.caller(next)
        name.text = caller.title
        detail.text = listOf("Incoming call", caller.kind.ifEmpty { caller.detail }).filter { it.isNotEmpty() }.joinToString("  ·  ")
        portrait.show(caller.person?.name.orEmpty(), data.photo(caller.person?.photo) { call?.let { show(it, room) } })
        val wide = look.dpOf(room) >= 640
        orientation = if (wide) HORIZONTAL else VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        who.layoutParams = if (wide) LayoutParams(0, -2, 1f) else LayoutParams(-1, -2)
        decide.layoutParams = if (wide) LayoutParams(look.dp(330), -2) else LayoutParams(-1, -2).apply { topMargin = look.dp(12) }
        contentDescription = "${caller.title} is calling"
    }
}

/** A call that goes on while the driver looks at the map. */
@SuppressLint("ViewConstructor")
internal class CallStrip(context: Context, private val look: PhoneLook, private val act: CallActions) : LinearLayout(context) {
    private var call: CarCall? = null
    private var muted = false
    /** Also a short name leaves enough to hit: a tap on it opens the page of the call. */
    private val name = look.text(17f, strong = true).apply { minWidth = look.dp(104); maxWidth = look.dp(190) }
    private val time = look.text(15f, color = look.colors.accent()).apply { fontFeatureSettings = "tnum" }
    private val clock = Clock(time)
    private val mute = look.button(com.newera.launcher.R.drawable.nl_mic, "Mute", 18) { act.mute(!muted) }
    private val end = look.button(R.drawable.phone_end, "End call", 16) { call?.let(act::end) }.apply {
        background = look.surface(PhoneLook.END, PhoneLook.RADIUS)
        imageTintList = android.content.res.ColorStateList.valueOf(InterfaceDesign.foreground(PhoneLook.END))
    }

    init {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = look.raised(STRIP, look.pressableGlass(STRIP))
        foreground = look.ring(STRIP)
        setPadding(look.dp(20), look.dp(4), look.dp(4), look.dp(4))
        isFocusable = true
        translationZ = look.dp(12).toFloat()
        addView(look.column().apply {
            addView(name, LayoutParams(-2, -2))
            addView(time, LayoutParams(-2, -2).apply { topMargin = look.dp(3) })
        }, LayoutParams(-2, -2).apply { marginEnd = look.dp(10) })
        addView(mute, LayoutParams(look.dp(60), look.dp(60)))
        addView(end, LayoutParams(look.dp(76), look.dp(60)).apply { marginStart = look.dp(4) })
        Ui.asButton(this, null)
        setOnClickListener { act.openCall() }
    }

    fun show(board: CallBoard) {
        val front = board.front
        call = front
        clock.show(front)
        if (front == null) return
        val caller = act.caller(front)
        name.text = caller.title
        muted = board.sound?.muted == true
        mute.shown(board.full)
        mute.setImageResource(if (muted) R.drawable.phone_mute else com.newera.launcher.R.drawable.nl_mic)
        mute.imageTintList = android.content.res.ColorStateList.valueOf(if (muted) look.colors.accent() else look.colors.text())
        mute.contentDescription = if (muted) "Turn the microphone on" else "Mute"
        contentDescription = "Call with ${caller.title}. Open"
    }

    /** Around the [PhoneLook.RADIUS] of the button in it. */
    private companion object { const val STRIP = PhoneLook.RADIUS + 4f }
}

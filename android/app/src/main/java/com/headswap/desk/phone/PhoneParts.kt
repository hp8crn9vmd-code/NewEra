package com.headswap.desk.phone

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.newera.launcher.ui.Ui
import com.headswap.desk.R
import com.newera.launcher.R as LauncherR

/** The search above a list. It is always in sight, and the keyboard comes only when somebody taps it. */
@SuppressLint("ViewConstructor")
internal class SearchField(context: Context, private val look: PhoneLook, private val leave: () -> Unit, private val changed: () -> Unit) : LinearLayout(context) {
    private val hint = look.text(19f, color = look.colors.textMuted()).apply { text = HINT; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val editor = EditText(context).apply {
        hint = HINT
        setHintTextColor(look.colors.textMuted())
        setTextColor(look.colors.text())
        textSize = 19f
        typeface = Ui.font(context, false)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        showSoftInputOnFocus = false
        background = null
        setPadding(0, 0, 0, 0)
        setOnClickListener { edit() }
        setOnEditorActionListener { _, action, _ -> (action == EditorInfo.IME_ACTION_SEARCH).also { if (it) dismissInput() } }
        setOnFocusChangeListener { _, _ -> post(changed) }
    }
    private val clear = look.button(LauncherR.drawable.nl_close, "Close the search", 17) { if (editor.length() == 0) close() else editor.text.clear() }

    /** The list shows what was found, or everybody while nothing is typed yet. */
    var active = false
        private set
    val isEditing get() = editor.hasFocus()
    val query get() = editor.text.toString()

    init {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        gravity = Gravity.CENTER_VERTICAL
        background = look.pressableGlass(PhoneLook.SMALL)
        foreground = look.ring(PhoneLook.SMALL)
        setPadding(look.dp(18), 0, 0, 0)
        contentDescription = HINT
        addView(look.picture(LauncherR.drawable.nl_search, look.colors.accent()), LayoutParams(look.dp(22), look.dp(22)))
        addView(hint, LayoutParams(0, -2, 1f).apply { marginStart = look.dp(12) })
        addView(editor, LayoutParams(0, -1, 1f).apply { marginStart = look.dp(12) })
        addView(clear, LayoutParams(look.dp(60), -1))
        Ui.asButton(this, null)
        editor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) {
                clear.contentDescription = if (text.isEmpty()) "Close the search" else "Clear the search"
                clear.tooltipText = clear.contentDescription
                if (active) changed()
            }
            override fun afterTextChanged(text: Editable) = Unit
        })
        setOnClickListener { open() }
        paint()
    }

    private fun paint() {
        hint.shown(!active)
        editor.shown(active)
        clear.shown(active)
        isClickable = !active
        isFocusable = !active
    }

    private fun edit() {
        editor.requestFocus()
        context.getSystemService(InputMethodManager::class.java)?.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun open() {
        active = true
        paint()
        edit()
        changed()
    }

    /** Shows what matches these words, without the keyboard. */
    fun search(words: String) {
        dismissInput()
        active = true
        paint()
        editor.setText(words)
        editor.setSelection(editor.length())
        changed()
    }

    fun close(): Boolean {
        if (!active) return false
        dismissInput()
        active = false
        editor.text.clear()
        paint()
        changed()
        return true
    }

    fun dismissInput() {
        if (!editor.hasFocus()) return
        editor.windowToken?.let { context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(it, 0) }
        leave()
        editor.clearFocus()
    }

    private companion object { const val HINT = "Search" }
}

/** Two words beside each other in one capsule. One of them is on, or none. */
@SuppressLint("ViewConstructor")
internal class Segments(context: Context, private val look: PhoneLook, names: List<String>, choose: (Int) -> Unit) : LinearLayout(context) {
    private val cells: List<TextView> = names.mapIndexed { index, name ->
        look.text(17.5f).apply {
            text = name
            contentDescription = name
            gravity = Gravity.CENTER
            isFocusable = true
            setPadding(look.dp(22), 0, look.dp(22), 0)
            foreground = look.ring(PhoneLook.INNER)
            Ui.asButton(this, null)
            setOnClickListener { choose(index) }
        }
    }

    init {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        background = look.glass(PhoneLook.SMALL)
        val inset = look.dp(4)
        setPadding(inset, inset, inset, inset)
        cells.forEach { addView(it, LayoutParams(-2, -1)) }
        show(0)
    }

    fun show(chosen: Int) = cells.forEachIndexed { index, cell ->
        val on = index == chosen
        cell.background = look.surface(if (on) look.colors.surfaceHigh() else 0, PhoneLook.INNER)
        cell.typeface = Ui.font(context, on)
        cell.isSelected = on
    }
}

/** The pages of the phone in one capsule at the lower edge: a symbol above its name, and the open one in colour. */
@SuppressLint("ViewConstructor")
internal class TabBar(context: Context, private val look: PhoneLook, tabs: List<PhonePage.Tab>, open: (PhonePage.Tab) -> Unit) : LinearLayout(context) {
    private class Cell(val tab: PhonePage.Tab, val view: LinearLayout, val icon: android.widget.ImageView, val name: TextView)
    private val cells = tabs.map { tab ->
        val icon = look.picture(tab.icon)
        val name = look.text(14f, strong = true).apply { text = tab.title; gravity = Gravity.CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        Cell(tab, look.column().apply {
            gravity = Gravity.CENTER
            isFocusable = true
            contentDescription = tab.title
            foreground = look.ring(PhoneLook.INNER)
            addView(icon, LayoutParams(look.dp(28), look.dp(28)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            addView(name, LayoutParams(-1, -2).apply { topMargin = look.dp(5) })
            Ui.asButton(this, null)
            setOnClickListener { open(tab) }
        }, icon, name)
    }

    init {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        background = look.raised(PhoneLook.RADIUS)
        elevation = look.dp(8).toFloat()
        isClickable = true // The list runs on below it.
        val inset = look.dp(5)
        setPadding(inset, inset, inset, inset)
        cells.forEach { addView(it.view, LayoutParams(0, -1, 1f)) }
    }

    fun show(tab: PhonePage.Tab) = cells.forEach { cell ->
        val on = cell.tab == tab
        // The open one lies in glass, as the open app does in the bar of the launcher.
        cell.view.background = if (on) look.pressableGlass(PhoneLook.INNER) else look.surface(0, PhoneLook.INNER)
        cell.view.isSelected = on
        val ink = if (on) look.colors.accent() else look.colors.text()
        cell.icon.imageTintList = ColorStateList.valueOf(ink)
        cell.name.setTextColor(ink)
    }
}

/**
 * Calls are heard in the car over Bluetooth only. While that is missing, every page says so and offers to change it. Where
 * there is little room, the symbol and what a tap does are enough.
 */
@SuppressLint("ViewConstructor")
internal class BluetoothOffer(context: Context, look: PhoneLook, private val size: Size, turnOn: () -> Unit) : LinearLayout(context) {
    enum class Size { SENTENCE, SHORT, WORD }

    private val text = look.text(15.5f).apply { maxLines = 2; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val word = look.text(16f, strong = true, color = look.colors.accent()).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }

    init {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        gravity = Gravity.CENTER_VERTICAL
        background = look.pressableGlass(PhoneLook.SMALL)
        foreground = look.ring(PhoneLook.SMALL)
        isFocusable = true
        setPadding(look.dp(if (size == Size.WORD) 16 else 20), 0, look.dp(if (size == Size.WORD) 18 else 22), 0)
        addView(look.picture(R.drawable.ic_bluetooth, look.colors.accent()), LayoutParams(look.dp(24), look.dp(24)))
        addView(text, LayoutParams(0, -2, 1f).apply { marginStart = look.dp(12); marginEnd = look.dp(10) })
        addView(word, LayoutParams(-2, -2).apply { if (size == Size.WORD) marginStart = look.dp(8) })
        text.shown(size != Size.WORD)
        Ui.asButton(this, null)
        setOnClickListener { turnOn() }
        shown(false)
    }

    /** [off]: Bluetooth itself. Otherwise only the car is missing. */
    fun show(off: Boolean) {
        text.text = when (size) {
            Size.SENTENCE -> if (off) "Bluetooth is off. Calls stay on the phone" else "Your car is not connected for calls"
            else -> if (off) "Bluetooth is off" else "No car connected"
        }
        word.text = if (off) "Turn on" else "Connect"
        contentDescription = if (off) "Bluetooth is off. Turn on" else "Your car is not connected for calls. Connect"
    }
}

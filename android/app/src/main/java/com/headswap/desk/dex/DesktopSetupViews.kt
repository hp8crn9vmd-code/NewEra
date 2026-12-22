package com.headswap.desk.dex

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.View
import android.view.Gravity
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.ScrollView
import com.headswap.desk.R
import com.headswap.desk.ui.InterfaceDesign
import android.widget.TextView

/** One palette for every NewEra screen, so state colors mean the same thing everywhere. */
internal object NewEraPalette {
    val background = InterfaceDesign.BACKGROUND
    val surface = InterfaceDesign.SURFACE
    val surfaceRaised = InterfaceDesign.SURFACE_RAISED
    val surfaceDisabled = InterfaceDesign.SURFACE
    val outline = InterfaceDesign.OUTLINE
    val textPrimary = InterfaceDesign.TEXT
    val textSecondary = InterfaceDesign.MUTED
    val accent = InterfaceDesign.ACCENT
    val success = InterfaceDesign.SUCCESS
    val warning = InterfaceDesign.WARNING
    val danger = InterfaceDesign.DANGER
    val neutral = InterfaceDesign.NEUTRAL
    val onAccent = InterfaceDesign.foreground(InterfaceDesign.ACCENT)
    val successFill = InterfaceDesign.POSITIVE_FILL
    val dangerFill = InterfaceDesign.DANGER_FILL
}

/** A button whose disabled look is a uniform fade, independent of its background drawable. */
internal class NewEraButton(context: Context) : Button(context) {
    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.68f
    }
}

/**
 * A setting that opens a list of choices. Callers keep writing "Label: Value ▾"; the row shows the
 * label small, the value prominent and a chevron, left-aligned like every other settings row.
 */
internal class ChoiceButton(context: Context) : Button(context) {
    private val secondary = NewEraPalette.textSecondary
    private var shown: String? = null
    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.68f
    }
    override fun setText(text: CharSequence?, type: BufferType?) {
        val raw = text?.toString().orEmpty().removeSuffix("▾").trimEnd()
        // Screens refresh every second with the same "Label: Value ▾"; skip identical relayouts.
        if (raw == shown) return
        shown = raw
        contentDescription = raw.ifEmpty { null }
        val split = raw.indexOf(": ")
        if (split <= 0) { super.setText(raw, type); return }
        val label = raw.substring(0, split)
        val value = raw.substring(split + 2)
        val styled = android.text.SpannableStringBuilder(label).apply {
            setSpan(android.text.style.ForegroundColorSpan(secondary), 0, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(android.text.style.RelativeSizeSpan(0.82f), 0, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append("\n")
            val start = length
            append(value)
            setSpan(android.text.style.StyleSpan(Typeface.BOLD), start, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        super.setText(styled, BufferType.SPANNABLE)
    }
}

/** Shared spacing and controls for the phone's connection and settings screens. */
internal class DesktopSetupViews(private val context: Context) {
    val background = NewEraPalette.background
    private val cardColor = NewEraPalette.surface
    private val primary = NewEraPalette.textPrimary
    private val secondary = NewEraPalette.textSecondary

    /** Visual weight of a button: one filled action per card, the rest quiet. */
    enum class Emphasis { PRIMARY, SECONDARY, QUIET }

    /** Connection state as the user reads it, independent of the button label. */
    enum class Tone { NEUTRAL, PROGRESS, SUCCESS, WARNING, ATTENTION }

    fun toneColor(tone: Tone) = when (tone) {
        Tone.NEUTRAL -> NewEraPalette.neutral
        Tone.PROGRESS -> NewEraPalette.accent
        Tone.WARNING -> NewEraPalette.warning
        Tone.SUCCESS -> NewEraPalette.success
        Tone.ATTENTION -> NewEraPalette.danger
    }

    fun dp(value: Int) = (context.resources.displayMetrics.density * value + 0.5f).toInt()
    fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun brand(parent: LinearLayout, size: Int = 56) = ImageView(context).apply {
        setImageBitmap(com.headswap.desk.BrandArtwork.bitmap(resources))
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        parent.addView(this, LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginEnd = dp(10) })
    }

    fun section(parent: LinearLayout, heading: String? = null, highlighted: Boolean = false): LinearLayout = column().apply {
        setPadding(dp(16), dp(12), dp(16), dp(14))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(NewEraPalette.surfaceRaised, cardColor)).apply {
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), if (highlighted) NewEraPalette.accent else NewEraPalette.outline)
        }
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        if (heading != null) caption(this, heading)
    }

    /** Restrained section heading; use ordinary words instead of all-caps decoration. */
    fun caption(parent: LinearLayout, value: String) = text(parent, value, 14f, true).apply {
        setTextColor(primary)
        letterSpacing = 0.02f
        setPadding(0, dp(2), 0, dp(6))
        isAllCaps = false
        isAccessibilityHeading = true
        contentDescription = value
    }

    /** A colored dot and short state word, e.g. "● Connected". */
    class StatusBadge(private val view: TextView, private val dot: GradientDrawable, private val ui: DesktopSetupViews) {
        private var shown: Pair<String, Tone>? = null
        fun show(label: String, tone: Tone, visible: Boolean) {
            val visibility = if (visible) View.VISIBLE else View.GONE
            if (view.visibility != visibility) view.visibility = visibility
            if (shown == label to tone) return
            shown = label to tone
            view.text = label
            val color = ui.toneColor(tone)
            view.setTextColor(color)
            dot.setColor(color)
        }
    }

    fun statusBadge(parent: LinearLayout): StatusBadge {
        val dot = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(dp(10), dp(10))
            setColor(NewEraPalette.neutral)
        }
        val view = TextView(context).apply {
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            letterSpacing = 0.04f
            compoundDrawablePadding = dp(8)
            setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(4))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        parent.addView(view, LinearLayout.LayoutParams(-2, -2))
        return StatusBadge(view, dot, this)
    }

    /** Segmented progress for multi-step flows: done and current steps use the accent color. */
    fun stepper(parent: LinearLayout, labels: List<String>, current: Int) {
        require(current in labels.indices)
        if (context.resources.configuration.fontScale > 1.15f ||
            context.resources.configuration.screenWidthDp in 1..339) {
            text(parent, "Step ${current + 1} of ${labels.size}: ${labels[current]}", 14f, true)
                .isAccessibilityHeading = true
            return
        }
        val row = LinearLayout(context).apply {
            contentDescription = "Step ${current + 1} of ${labels.size}: ${labels[current]}"
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        labels.forEachIndexed { index, label ->
            val cell = column().apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
            cell.addView(View(context).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(2).toFloat()
                    setColor(when {
                        index < current -> NewEraPalette.success
                        index == current -> NewEraPalette.accent
                        else -> NewEraPalette.outline
                    })
                }
            }, LinearLayout.LayoutParams(-1, dp(4)))
            text(cell, "${index + 1}. $label", 12f, index == current).apply {
                if (index < current) setTextColor(NewEraPalette.success)
                setPadding(0, dp(6), 0, 0)
            }
            row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f).apply { if (index > 0) marginStart = dp(8) })
        }
        parent.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(4) })
    }

    /** Square icon-only button (48 dp target, outlined) with a tinted vector icon. */
    fun iconButton(parent: LinearLayout, icon: Int, description: String, framed: Boolean = true,
        action: () -> Unit): android.widget.ImageButton =
        android.widget.ImageButton(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(if (framed) primary else secondary)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = description
            tooltipText = description
            val frame = if (framed) GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(NewEraPalette.surface)
                setStroke(dp(1), NewEraPalette.outline)
            } else null
            // Unframed: a quiet 22 dp glyph with a round ripple, still a 48 dp touch target.
            background = RippleDrawable(ColorStateList.valueOf(Color.argb(50, 255, 255, 255)), frame,
                if (framed) null else GradientDrawable().apply { setShape(GradientDrawable.OVAL); setColor(Color.WHITE) })
            val inset = dp(if (framed) 12 else 13)
            setPadding(inset, inset, inset, inset)
            setOnClickListener { action() }
            parent.addView(this, LinearLayout.LayoutParams(dp(48), dp(48)))
        }

    class Tile(val view: LinearLayout, val icon: ImageView, val label: TextView)

    /** Equal-width icon + label tile for a row of quick actions (e.g. Updates, Settings). */
    fun tile(parent: LinearLayout, icon: Int, label: String, first: Boolean, action: () -> Unit): Tile {
        val view = column().apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(76)
            setPadding(dp(8), dp(12), dp(8), dp(12))
            isClickable = true
            isFocusable = true
            contentDescription = label
            background = RippleDrawable(ColorStateList.valueOf(Color.argb(45, 255, 255, 255)),
                GradientDrawable().apply {
                    setColor(cardColor); cornerRadius = dp(16).toFloat(); setStroke(dp(1), NewEraPalette.outline)
                }, null)
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Button::class.java.name
                }
            }
            setOnClickListener { action() }
        }
        val image = ImageView(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(primary)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        view.addView(image, LinearLayout.LayoutParams(dp(24), dp(24)))
        val text = TextView(context).apply {
            this.text = label
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(primary)
            setPadding(0, dp(8), 0, 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        view.addView(text, LinearLayout.LayoutParams(-2, -2))
        val vertical = parent.orientation == LinearLayout.VERTICAL
        parent.addView(view, LinearLayout.LayoutParams(if (vertical) -1 else 0, -2, if (vertical) 0f else 1f).apply {
            if (!first) { if (vertical) topMargin = dp(8) else marginStart = dp(10) }
        })
        return Tile(view, image, text)
    }

    /** Back control and page title on one line, for secondary screens. */
    fun pageHeader(
        parent: LinearLayout,
        title: String,
        backLabel: String = context.getString(R.string.ux_back),
        back: () -> Unit,
    ): TextView {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            parent.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        iconButton(row, R.drawable.ic_back, backLabel, action = back)
        return text(row, title, 22f, true).apply {
            isAccessibilityHeading = true
            setPaddingRelative(dp(12), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
    }

    /** Two side-by-side buttons, e.g. Back and Close at the bottom of a wizard. */
    fun buttonRow(parent: LinearLayout): LinearLayout = LinearLayout(context).apply {
        orientation = if (context.resources.configuration.fontScale > 1.15f ||
            context.resources.configuration.screenWidthDp in 1..339) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
    }

    fun inRow(button: Button, first: Boolean) {
        val vertical = (button.parent as? LinearLayout)?.orientation == LinearLayout.VERTICAL
        button.layoutParams = LinearLayout.LayoutParams(if (vertical) -1 else 0, -2, if (vertical) 0f else 1f).apply {
            topMargin = dp(6); if (!first && !vertical) marginStart = dp(8)
        }
    }

    /** Wraps a page column so wide head-unit or tablet screens keep a readable line length. */
    fun readableWidth(content: LinearLayout, maxDp: Int = 720): View = object : android.widget.FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val available = MeasureSpec.getSize(widthMeasureSpec)
            val cap = dp(maxDp)
            val lp = content.layoutParams as LayoutParams
            val target = if (available > cap) cap else LayoutParams.MATCH_PARENT
            if (lp.width != target) { lp.width = target; content.layoutParams = lp }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }.apply {
        addView(content, android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL))
    }

    /** Apply real system-bar, cutout and keyboard insets consistently to phone subpages. */
    fun phoneScroll(activity: android.app.Activity, content: LinearLayout): ScrollView {
        activity.window.setDecorFitsSystemWindows(false)
        return ScrollView(context).apply {
            setBackgroundColor(backgroundColorForScroll())
            isFillViewport = true
            addView(readableWidth(content))
            setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(android.view.WindowInsets.Type.systemBars() or
                    android.view.WindowInsets.Type.ime() or android.view.WindowInsets.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        }
    }

    private fun backgroundColorForScroll() = NewEraPalette.background

    fun group(parent: LinearLayout): LinearLayout = column().apply {
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
    }

    fun text(parent: LinearLayout, value: String, size: Float = 14f, bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(if (bold) primary else secondary)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(3), 0, dp(4))
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
    }

    fun button(parent: LinearLayout, label: String, emphasis: Emphasis = Emphasis.SECONDARY, action: () -> Unit): Button = NewEraButton(context).apply {
        text = label
        isAllCaps = false
        textSize = if (emphasis == Emphasis.PRIMARY) 16f else 15f
        if (emphasis == Emphasis.PRIMARY) setTypeface(typeface, Typeface.BOLD)
        minHeight = dp(if (emphasis == Emphasis.PRIMARY) 56 else 48)
        stateListAnimator = null
        setSingleLine(false)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        backgroundTintList = null
        setEmphasis(emphasis)
        setOnClickListener { action() }
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(2) })
    }

    /** A left-aligned row for a list choice; see [ChoiceButton]. */
    fun choice(parent: LinearLayout, label: String, action: () -> Unit): Button = ChoiceButton(context).apply {
        isAllCaps = false
        textSize = 16f
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        minHeight = dp(56)
        stateListAnimator = null
        setSingleLine(false)
        setLineSpacing(dp(2).toFloat(), 1f)
        setPaddingRelative(dp(14), dp(8), dp(12), dp(8))
        backgroundTintList = null
        setEmphasis(Emphasis.SECONDARY)
        val chevron = context.getDrawable(com.headswap.desk.R.drawable.ic_chevron)?.mutate()?.apply {
            setTint(secondary); setBounds(0, 0, dp(18), dp(18))
        }
        setCompoundDrawablesRelative(null, null, chevron, null)
        compoundDrawablePadding = dp(8)
        text = label
        setOnClickListener { action() }
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(2) })
    }

    /** Restyles a button in place; [fill] overrides the primary color (e.g. red for Disconnect). */
    fun Button.setEmphasis(emphasis: Emphasis, fill: Int? = null) {
        val enabledColor = when (emphasis) {
            Emphasis.PRIMARY -> fill ?: NewEraPalette.accent
            Emphasis.SECONDARY -> NewEraPalette.surfaceRaised
            Emphasis.QUIET -> Color.TRANSPARENT
        }
        // Disabled state is shown by NewEraButton's alpha, so the fill never depends on drawable state.
        val shape = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(enabledColor)
            if (emphasis == Emphasis.QUIET) setStroke(dp(1), NewEraPalette.outline)
        }
        background = RippleDrawable(ColorStateList.valueOf(Color.argb(50, 255, 255, 255)), shape, null)
        setTextColor(if (emphasis == Emphasis.PRIMARY) InterfaceDesign.foreground(enabledColor) else primary)
    }

    class HelpRow(val view: LinearLayout, val info: Button)

    /** A separate accessible target: disabling the setting must never disable its explanation. */
    fun help(control: View, title: String, message: () -> String): HelpRow {
        val parent = control.parent as LinearLayout
        val position = parent.indexOfChild(control)
        val originalParams = control.layoutParams
        parent.removeViewAt(position)
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
        }
        parent.addView(row, position, originalParams)
        row.addView(control, LinearLayout.LayoutParams(0, -2, 1f))
        val info = button(row, "ⓘ") {
            AlertDialog.Builder(context).setTitle(title).setMessage(message())
                .setPositiveButton("Got it", null).show()
        }.apply {
            contentDescription = "Help: $title"
            tooltipText = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            background = RippleDrawable(ColorStateList.valueOf(Color.argb(45, 255, 255, 255)), null, null)
            setTextColor(secondary)
            includeFontPadding = false
            minWidth = 0
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(6) }
        }
        return HelpRow(row, info)
    }

    class NavigationRow(val view: View, private val summary: TextView, private val chevron: ImageView) {
        private var expanded: Boolean? = null
        private var summaryValue: String? = null

        fun updateSummary(value: String) {
            if (summaryValue == value) return
            summaryValue = value
            if (summary.text.toString() != value) summary.text = value
            summary.visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
            updateStateDescription()
        }

        fun setExpanded(open: Boolean) {
            if (expanded == open) return
            expanded = open
            chevron.rotation = if (open) -90f else 90f
            updateStateDescription()
        }

        private fun updateStateDescription() {
            val state = expanded?.let { if (it) "Expanded" else "Collapsed" }
            val value = listOfNotNull(summaryValue?.takeIf { it.isNotEmpty() }, state).joinToString(", ")
            if (view.stateDescription?.toString().orEmpty() != value) view.stateDescription = value.takeIf { it.isNotEmpty() }
        }
    }

    /** One accessible target with a wrapping title and status, rather than a stack of large buttons. */
    fun navigation(parent: LinearLayout, label: String, summary: String = "", icon: Int? = null, action: () -> Unit): NavigationRow {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isClickable = true
            isFocusable = true
            contentDescription = label
            background = RippleDrawable(ColorStateList.valueOf(Color.argb(45, 255, 255, 255)),
                GradientDrawable().apply {
                    setColor(cardColor); cornerRadius = dp(16).toFloat(); setStroke(dp(1), NewEraPalette.outline)
                }, null)
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Button::class.java.name
                }
            }
            setOnClickListener { action() }
        }
        if (icon != null) row.addView(ImageView(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(secondary)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(14) })
        val copy = column().apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        text(copy, label, 16f, true)
        val detail = text(copy, summary, 13f)
        val chevron = ImageView(context).apply {
            setImageResource(com.headswap.desk.R.drawable.ic_chevron)
            imageTintList = ColorStateList.valueOf(secondary)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(chevron, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(10) })
        parent.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        return NavigationRow(row, detail, chevron).also { it.updateSummary(summary) }
    }

    class PermissionRow(private val row: NavigationRow, private val mark: ImageView) {
        val view: View get() = row.view
        private var shown: Boolean? = null
        private var first = true
        fun update(granted: Boolean?, detail: String, required: Boolean = true) {
            if (first || shown != granted) {
                first = false
                shown = granted
                mark.setImageResource(when (granted) {
                    true -> com.headswap.desk.R.drawable.ic_check
                    false -> com.headswap.desk.R.drawable.ic_close
                    null -> com.headswap.desk.R.drawable.ic_minus
                })
                mark.imageTintList = ColorStateList.valueOf(when (granted) {
                    true -> NewEraPalette.success
                    false -> if (required) NewEraPalette.danger else NewEraPalette.neutral
                    null -> NewEraPalette.neutral
                })
            }
            val description = if (required) detail else "Optional · $detail"
            row.updateSummary(description)
            view.stateDescription = (when (granted) {
                true -> "Access granted. "
                false -> if (required) "No access. " else "Not enabled; optional. "
                null -> "Check in Android. "
            }) + description
        }
    }

    /** Read-only permission state; tapping the row opens the real Android permission flow. */
    fun permission(parent: LinearLayout, label: String, action: () -> Unit): PermissionRow {
        val row = navigation(parent, label, action = action)
        val mark = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        (row.view as LinearLayout).addView(mark, 0, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(14) })
        return PermissionRow(row, mark)
    }

    class Toggle(val row: LinearLayout, val control: Switch) {
        fun setEnabled(enabled: Boolean) {
            control.isEnabled = enabled
            row.isEnabled = enabled
            row.alpha = if (enabled) 1f else 0.6f
        }
    }

    fun toggle(parent: LinearLayout, label: String, checked: Boolean, change: (Boolean) -> Unit): Toggle {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(54)
        }
        val title = TextView(context).apply {
            text = label
            textSize = 16f
            setTextColor(primary)
            setPaddingRelative(0, dp(6), dp(12), dp(6))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        val control = Switch(context).apply {
            contentDescription = label
            showText = false
            minWidth = dp(48)
            minHeight = dp(48)
            gravity = Gravity.CENTER
            thumbTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(NewEraPalette.success, Color.rgb(190, 201, 215))
            )
            trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(NewEraPalette.successFill, Color.rgb(96, 108, 123))
            )
            isChecked = checked
            setOnCheckedChangeListener { _, on -> change(on) }
        }
        row.addView(control, LinearLayout.LayoutParams(-2, -2))
        row.setOnClickListener { if (control.isEnabled) control.performClick() }
        row.isFocusable = false
        row.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        parent.addView(row, LinearLayout.LayoutParams(-1, -2))
        return Toggle(row, control)
    }
}

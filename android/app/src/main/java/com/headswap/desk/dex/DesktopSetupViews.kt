package com.headswap.desk.dex

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.headswap.desk.R
import com.newera.launcher.core.Palette
import com.newera.launcher.R as LauncherR

/** A button whose disabled look is a uniform fade, independent of its background drawable. */
internal class NewEraButton(context: Context) : Button(context) {
    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.5f
    }
}

/**
 * The building blocks of every NewEra screen on the phone. They speak the language of the car screen: ink on a quiet
 * ground, bold capitals for headings, a fine line from edge to edge between two sections, and orange for one thing only,
 * the next step or a tick. Light or dark follows the phone.
 *
 * A page is a title, then sections. A section holds rows that belong together, its heading above them and its
 * explanation below. A row says one thing and shows its present value. One filled button per page.
 */
internal class DesktopSetupViews(private val context: Context) {
    val look: Palette = if (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_NO)
        Palette.LIGHT else Palette.DARK
    val background get() = look.bg
    private val density = context.resources.displayMetrics.density
    private val regular: Typeface = context.resources.getFont(LauncherR.font.nl_barlow)
    private val bold: Typeface = Typeface.create(regular, 700, false)

    /** Visual weight of a button: one orange action per page. STRONG ends something and is ink, not orange. */
    enum class Emphasis { PRIMARY, STRONG, SECONDARY, QUIET }

    fun dp(value: Int) = (density * value + 0.5f).toInt()
    fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    fun group(parent: LinearLayout): LinearLayout = column().apply { parent.addView(this, LinearLayout.LayoutParams(-1, -2)) }

    private val narrow: Boolean get() = context.resources.configuration.fontScale > 1.15f ||
        context.resources.configuration.screenWidthDp in 1..339

    /** The distance of everything from the edge. Only lines reach it. */
    private val margin = dp(if (narrow) 20 else 28)

    /** A column that already keeps the margin for whatever is inside. */
    private class Inset(context: Context) : LinearLayout(context) { init { orientation = VERTICAL } }
    private fun edge(parent: View) = if (generateSequence(parent) { it.parent as? View }.any { it is Inset }) 0 else margin

    private fun shape(fill: Int, stroke: Int = 0) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = 6 * density
        if (stroke != 0) setStroke(maxOf(1, (1.5f * density).toInt()), stroke)
    }
    private fun ripple() = RippleDrawable(ColorStateList.valueOf(look.press()), null, android.graphics.drawable.ColorDrawable(Color.WHITE))

    /** The fine line above a section, from one edge of the page to the other. */
    private inner class Rule : Drawable() {
        private val paint = Paint().apply { color = look.line }
        override fun draw(canvas: Canvas) = canvas.drawRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(),
            bounds.top + maxOf(1f, density.toInt().toFloat()), paint)
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun label(parent: LinearLayout, value: String, size: Float, strong: Boolean = false, color: Int = look.text) = TextView(context).apply {
        text = value
        textSize = size
        typeface = if (strong) bold else regular
        setTextColor(color)
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
    }

    fun text(parent: LinearLayout, value: String, size: Float = 15f, strong: Boolean = false) =
        label(parent, value, size, strong, if (strong) look.text else look.textMuted).apply {
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(3), 0, dp(4))
            (layoutParams as LinearLayout.LayoutParams).apply { val edge = edge(parent); marginStart = edge; marginEnd = edge }
        }

    /** Bold capitals. They are large already, so they grow less than the text when the phone's font is large. */
    private fun heading(parent: LinearLayout, value: String, size: Int) = label(parent, value, 0f, strong = true).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size * density * context.resources.configuration.fontScale.coerceIn(.85f, 1.3f))
        isAllCaps = true
        includeFontPadding = false
        isAccessibilityHeading = true
        contentDescription = value
    }

    /** One line to type in. */
    fun field(hint: String) = EditText(context).apply {
        this.hint = hint
        typeface = regular
        textSize = 18f
        minHeight = dp(52)
        setTextColor(look.text)
        setHintTextColor(look.textMuted)
        backgroundTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(look.accent, look.line))
        setSingleLine(true)
    }

    // ---------------------------------------------------------------- page

    private fun header(parent: LinearLayout) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(64)
        setPaddingRelative(margin, 0, margin, 0)
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
    }

    /** The name of the app, small: on this page the state is the headline. Room for one control at the end. */
    fun brandHeader(parent: LinearLayout, title: String): LinearLayout = header(parent).apply {
        heading(this, title, 18).layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        setPaddingRelative(margin, 0, margin - dp(12), 0)
    }

    /** A title on its own, for a page that has nothing to go back to. */
    fun title(parent: LinearLayout, title: String): TextView = heading(header(parent), title, 32).apply { setPadding(0, dp(16), 0, dp(12)) }

    /** Back control and page title on one line, for secondary screens. */
    fun pageHeader(parent: LinearLayout, title: String, backLabel: String = "Back", back: () -> Unit): TextView {
        val row = header(parent)
        iconButton(row, R.drawable.ic_back, backLabel, action = back)
            .apply { (layoutParams as LinearLayout.LayoutParams).marginStart = -dp(12) }
        return heading(row, title, 28).apply {
            setPadding(dp(4), dp(8), 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
    }

    /** A quiet glyph with a round ripple and a 48 dp target. */
    fun iconButton(parent: LinearLayout, icon: Int, description: String, action: () -> Unit): ImageButton =
        ImageButton(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(look.text)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = description
            tooltipText = description
            background = RippleDrawable(ColorStateList.valueOf(look.press()), null,
                GradientDrawable().apply { setShape(GradientDrawable.OVAL); setColor(Color.WHITE) })
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { action() }
            parent.addView(this, LinearLayout.LayoutParams(dp(48), dp(48)))
        }

    /** Wraps a page column so wide head-unit or tablet screens keep a readable line length. */
    fun readableWidth(content: LinearLayout, maxDp: Int = 720): View = object : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val available = MeasureSpec.getSize(widthMeasureSpec)
            val cap = dp(maxDp)
            val lp = content.layoutParams as LayoutParams
            val target = if (available > cap) cap else LayoutParams.MATCH_PARENT
            if (lp.width != target) { lp.width = target; content.layoutParams = lp }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }.apply {
        addView(content, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL))
    }

    /** The column of a page. Its sections reach the edges and keep the margin themselves. */
    fun page(): LinearLayout = column().apply { setPadding(0, dp(4), 0, dp(32)) }

    /** Apply real system-bar, cutout and keyboard insets consistently to phone subpages. */
    fun phoneScroll(activity: android.app.Activity, content: LinearLayout): ScrollView {
        activity.window.setDecorFitsSystemWindows(false)
        return ScrollView(context).apply {
            setBackgroundColor(look.bg)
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

    /** The steps as a list to tick off: done is ticked and struck through, the present one is bold. */
    fun stepper(parent: LinearLayout, labels: List<String>, current: Int) {
        require(current in labels.indices)
        val list = column().apply {
            contentDescription = "Step ${current + 1} of ${labels.size}: ${labels[current]}"
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            setPadding(margin, 0, margin, dp(20))
        }
        labels.forEachIndexed { index, label ->
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(36)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            row.addView(ImageView(context).apply { setImageDrawable(TickBox(look, density, always = index < current)) },
                LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(14) })
            label(row, label, 17f, index == current, if (index == current) look.text else look.textMuted).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                if (index < current) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            }
            list.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        parent.addView(list, LinearLayout.LayoutParams(-1, -2))
    }

    // ---------------------------------------------------------------- sections

    /** A section for content that is not a list: a state with its action, or a short text. */
    fun section(parent: LinearLayout, heading: String? = null): LinearLayout = Inset(context).apply {
        background = Rule()
        setPadding(margin, dp(22), margin, dp(24))
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
        if (heading != null) heading(this, heading, 24).setPadding(0, 0, 0, dp(8))
    }

    /** Rows that belong together, their heading above and their explanation below. Hidden as one. */
    class Card(val block: LinearLayout, val rows: LinearLayout, private val footer: TextView) {
        fun footer(value: String) {
            if (footer.text.toString() != value) footer.text = value
            footer.visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
        }
        fun visible(show: Boolean) {
            val next = if (show) View.VISIBLE else View.GONE
            if (block.visibility != next) block.visibility = next
        }
    }

    fun card(parent: LinearLayout, heading: String? = null, footer: String = ""): Card {
        val block = group(parent).apply {
            background = Rule()
            setPadding(0, dp(if (heading == null) 8 else 22), 0, dp(14))
        }
        if (heading != null) heading(block, heading, 24).setPaddingRelative(margin, 0, margin, dp(4))
        val rows = group(block)
        val note = text(block, "", 14f).apply { setPadding(0, dp(6), 0, dp(6)) }
        return Card(block, rows, note).also { it.footer(footer) }
    }

    /** One headline and one line: what the state is and what to do about it. */
    class Status(val view: LinearLayout, val title: TextView, val detail: TextView, private val done: View, private val progress: View) {
        fun show(heading: String, explanation: String, finished: Boolean = false, busy: Boolean = false) {
            if (title.text.toString() != heading) { title.text = heading; title.contentDescription = heading }
            if (detail.text.toString() != explanation) detail.text = explanation
            detail.visibility = if (explanation.isEmpty()) View.GONE else View.VISIBLE
            done.visibility = if (finished && !busy) View.VISIBLE else View.GONE
            progress.visibility = if (busy) View.VISIBLE else View.GONE
        }
    }

    fun status(parent: LinearLayout): Status {
        val view = group(parent)
        val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        view.addView(line, LinearLayout.LayoutParams(-1, -2))
        val title = heading(line, "", 34).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        fun sign(view: View) = view.apply {
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            line.addView(this, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginStart = dp(16) })
        }
        val done = sign(ImageView(context).apply { setImageDrawable(TickBox(look, density, always = true)); scaleType = ImageView.ScaleType.FIT_CENTER })
        val progress = sign(ProgressBar(context).apply { indeterminateTintList = ColorStateList.valueOf(look.accent) })
        return Status(view, title, text(view, "", 16f).apply { setPadding(0, dp(8), 0, 0) }, done, progress)
    }

    /** Instructions as numbered steps, each on its own line. */
    fun steps(parent: LinearLayout, vararg steps: String) {
        val edge = edge(parent)
        steps.forEachIndexed { index, step ->
            val row = LinearLayout(context).apply { setPaddingRelative(edge, dp(5), edge, dp(5)) }
            label(row, (index + 1).toString(), 17f, true).layoutParams = LinearLayout.LayoutParams(dp(28), -2)
            label(row, step, 17f).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f); setLineSpacing(dp(2).toFloat(), 1f) }
            parent.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
    }

    // ---------------------------------------------------------------- buttons

    fun button(parent: LinearLayout, label: String, emphasis: Emphasis = Emphasis.SECONDARY, action: () -> Unit): Button = NewEraButton(context).apply {
        text = label
        isAllCaps = false
        typeface = bold
        textSize = if (emphasis == Emphasis.PRIMARY) 19f else 17f
        minHeight = dp(if (emphasis == Emphasis.PRIMARY) 56 else 48)
        stateListAnimator = null
        setSingleLine(false)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        backgroundTintList = null
        setEmphasis(emphasis)
        setOnClickListener { action() }
        val edge = edge(parent)
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(if (emphasis == Emphasis.PRIMARY) 20 else 10); marginStart = edge; marginEnd = edge
        })
    }

    /** Restyles a button in place. */
    fun Button.setEmphasis(emphasis: Emphasis) {
        // Disabled state is shown by NewEraButton's alpha, so the fill never depends on drawable state.
        background = RippleDrawable(ColorStateList.valueOf(if (emphasis == Emphasis.STRONG) look.bg and 0x00ffffff or 0x2e000000 else look.press()),
            when (emphasis) {
                Emphasis.PRIMARY -> shape(look.accent)
                Emphasis.STRONG -> shape(look.text)
                Emphasis.SECONDARY -> shape(Color.TRANSPARENT, look.text)
                Emphasis.QUIET -> null
            }, shape(Color.WHITE))
        setTextColor(when (emphasis) {
            Emphasis.PRIMARY -> look.onAccent
            Emphasis.STRONG -> look.bg
            else -> look.text
        })
    }

    /** Two side-by-side buttons, e.g. Back and Close at the bottom of a wizard. */
    fun buttonRow(parent: LinearLayout): LinearLayout = LinearLayout(context).apply {
        orientation = if (narrow) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        val edge = edge(parent)
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { marginStart = edge; marginEnd = edge })
    }

    fun inRow(button: Button, first: Boolean) {
        val vertical = (button.parent as? LinearLayout)?.orientation == LinearLayout.VERTICAL
        button.layoutParams = LinearLayout.LayoutParams(if (vertical) -1 else 0, -2, if (vertical) 0f else 1f).apply {
            topMargin = dp(8); if (!first && !vertical) marginStart = dp(8)
        }
    }

    // ---------------------------------------------------------------- rows

    /** One accessible target: a title that says what it is and a line that says how it stands. */
    class Row(val view: LinearLayout, private val title: TextView, private val summary: TextView) {
        fun title(value: String) {
            if (title.text.toString() != value) { title.text = value; view.contentDescription = value }
        }
        fun summary(value: String) {
            if (summary.text.toString() != value) summary.text = value
            summary.visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
            if (view.stateDescription?.toString().orEmpty() != value) view.stateDescription = value.takeIf { it.isNotEmpty() }
        }
        fun visible(show: Boolean) {
            val next = if (show) View.VISIBLE else View.GONE
            if (view.visibility != next) view.visibility = next
        }
        var enabled: Boolean
            get() = view.isEnabled
            set(value) { if (view.isEnabled != value) { view.isEnabled = value; view.alpha = if (value) 1f else 0.5f } }
    }

    private fun rowShell(parent: LinearLayout, label: String, summary: String, leading: View? = null): Triple<LinearLayout, TextView, TextView> {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(60)
            setPaddingRelative(margin, dp(9), margin, dp(9))
        }
        if (leading != null) row.addView(leading)
        val copy = column().apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        val title = label(copy, label, 18f)
        val detail = label(copy, summary, 15f, color = look.textMuted).apply { setPadding(0, dp(2), 0, 0) }
        parent.addView(row, LinearLayout.LayoutParams(-1, -2))
        return Triple(row, title, detail)
    }

    private fun LinearLayout.asButton(label: String, action: () -> Unit) {
        isClickable = true
        isFocusable = true
        contentDescription = label
        background = ripple()
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        }
        setOnClickListener { action() }
    }

    /** The sign at the end of a row. */
    private fun LinearLayout.mark(sign: Drawable?, size: Int) = ImageView(context).also {
        it.setImageDrawable(sign)
        it.scaleType = ImageView.ScaleType.FIT_CENTER
        it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(it, LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginStart = dp(16) })
    }
    private fun LinearLayout.mark(icon: Int) = mark(context.getDrawable(icon), 18).apply { imageTintList = ColorStateList.valueOf(look.textMuted) }
    private fun LinearLayout.tick(yes: Boolean) = mark(TickBox(look, density, always = yes), TickBox.SIZE.toInt())

    /** Opens another page. */
    fun navigation(parent: LinearLayout, label: String, summary: String = "", action: () -> Unit): Row {
        val (row, title, detail) = rowShell(parent, label, summary)
        row.asButton(label, action)
        row.mark(R.drawable.ic_chevron)
        return Row(row, title, detail).also { it.summary(summary) }
    }

    /** Opens a list of values; the row shows the present one. */
    fun choice(parent: LinearLayout, label: String, action: () -> Unit): Row {
        val (row, title, detail) = rowShell(parent, label, "")
        row.asButton(label, action)
        row.mark(R.drawable.ic_expand)
        return Row(row, title, detail).also { it.summary("") }
    }

    /** Does something at once, such as sending a log. */
    fun action(parent: LinearLayout, label: String, summary: String = "", action: () -> Unit): Row {
        val (row, title, detail) = rowShell(parent, label, summary)
        row.asButton(label, action)
        return Row(row, title, detail).also { it.summary(summary) }
    }

    /**
     * An installed app with its icon, in shades of gray like the rest; a [sign] in its place keeps its own color.
     * Without an [action] the row only carries [control]s.
     */
    fun app(parent: LinearLayout, label: String, summary: String = "", icon: Drawable?, sign: Boolean = false, action: (() -> Unit)? = null): Row {
        val (row, title, detail) = rowShell(parent, label, summary, appIcon().apply { if (sign) colorFilter = null; setImageDrawable(icon) })
        if (action != null) { row.asButton(label, action); row.mark(R.drawable.ic_expand) }
        else {
            row.setPaddingRelative(margin, dp(6), margin - dp(14), dp(6))
            row.contentDescription = label
        }
        return Row(row, title, detail).also { it.summary(summary) }
    }

    fun appIcon() = ImageView(context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(16) }
    }

    /** A line of a list of apps: its icon, then its name. */
    fun appLine() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(60)
        setPaddingRelative(dp(24), dp(8), dp(24), dp(8))
        addView(appIcon())
        label(this, "", 18f).layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
    }

    /** A small control at the end of a row, such as Remove. */
    fun control(row: Row, icon: Int, description: String, action: () -> Unit): ImageButton =
        iconButton(row.view, icon, description, action).apply {
            imageTintList = ColorStateList.valueOf(look.textMuted)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

    private fun art(width: Int, height: Int) = ImageView(context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(dp(width), dp(height)).apply { marginEnd = dp(16) }
    }

    /** The car screen as a small picture beside its name. */
    fun screenChoice(parent: LinearLayout, action: () -> Unit): ScreenRow {
        val art = art(96, 54)
        val (row, title, detail) = rowShell(parent, "", "", art)
        row.asButton("", action)
        return ScreenRow(this, Row(row, title, detail), art, row.mark(R.drawable.ic_expand))
    }

    class ScreenRow(private val ui: DesktopSetupViews, val row: Row, private val art: ImageView, private val mark: ImageView) {
        fun show(name: String, detail: String, kind: CarScreenArt.Kind) {
            row.title(name); row.summary(detail)
            if ((art.drawable as? CarScreenArt)?.kind != kind) art.setImageDrawable(CarScreenArt(kind))
        }
        /** In a list of screens: whether this is the chosen one. */
        fun chosen(yes: Boolean) {
            mark.imageTintList = null
            mark.setImageDrawable(TickBox(ui.look, ui.density, always = yes))
            mark.layoutParams.apply { width = ui.dp(24); height = width }
            row.view.isSelected = yes
        }
    }

    /** What Android allows. The end of the row says it in a word, and a tap opens Android's own page. */
    class PermissionRow(private val row: Row, private val word: TextView, private val check: ImageView) {
        val view: View get() = row.view
        fun update(granted: Boolean?, detail: String, required: Boolean = true) {
            row.summary(detail)
            check.visibility = if (granted == true) View.VISIBLE else View.GONE
            word.visibility = if (granted == true) View.GONE else View.VISIBLE
            word.text = if (granted == null) "Check" else "Allow"
            view.stateDescription = (when (granted) {
                true -> "Access granted. "
                false -> if (required) "No access. " else "Not enabled; optional. "
                null -> "Check in Android. "
            }) + detail
        }
    }

    fun permission(parent: LinearLayout, label: String, action: () -> Unit): PermissionRow {
        val (row, title, detail) = rowShell(parent, label, "")
        row.asButton(label, action)
        val word = label(row, "", 17f, true).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(16) }
        }
        return PermissionRow(Row(row, title, detail), word, row.tick(true))
    }

    class Toggle(val row: LinearLayout, val control: CheckBox, private val label: String, private val detail: TextView) {
        fun setEnabled(enabled: Boolean) {
            control.isEnabled = enabled
            row.isEnabled = enabled
            row.alpha = if (enabled) 1f else 0.5f
        }
        fun summary(value: String) {
            if (detail.text.toString() != value) detail.text = value
            detail.visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
            // The box speaks for the whole row.
            val spoken = if (value.isEmpty()) label else "$label. $value"
            if (control.contentDescription != spoken) control.contentDescription = spoken
        }
    }

    fun toggle(parent: LinearLayout, label: String, checked: Boolean, summary: String = "", change: (Boolean) -> Unit): Toggle {
        val (row, _, detail) = rowShell(parent, label, summary)
        val control = CheckBox(context).apply {
            contentDescription = label
            buttonTintList = null
            buttonDrawable = TickBox(look, density, target = 48f)
            background = null
            minWidth = dp(48)
            minHeight = dp(48)
            isChecked = checked
            setOnCheckedChangeListener { _, on -> change(on) }
        }
        row.setPaddingRelative(margin, dp(6), margin, dp(6))
        row.addView(control, LinearLayout.LayoutParams(-2, -2))
        row.background = ripple()
        row.setOnClickListener { if (control.isEnabled) control.performClick() }
        row.isFocusable = false
        row.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        return Toggle(row, control, label, detail).also { it.summary(summary) }
    }

    /** Something to know or do, one line with a tap, and a cross where it can wait for good. */
    fun notice(parent: LinearLayout, dismiss: (() -> Unit)?, action: () -> Unit): Row {
        val (row, title, detail) = rowShell(parent, "", "")
        title.typeface = bold
        row.asButton("", action)
        if (dismiss == null) row.mark(R.drawable.ic_chevron)
        else {
            row.setPaddingRelative(margin, dp(6), margin - dp(14), dp(6))
            control(Row(row, title, detail), R.drawable.ic_close, "Hide", dismiss)
        }
        return Row(row, title, detail)
    }

    // ---------------------------------------------------------------- lists in a dialog

    /** One answer of a list, with a line that says what it means and, for a car screen, its picture. */
    class Option(val title: String, val detail: String = "", val art: CarScreenArt.Kind? = null)

    /** The content of a question, in line with its title. */
    fun dialogColumn(): LinearLayout = Inset(context).apply { setPadding(dp(24), dp(8), dp(24), 0) }

    /** A single choice where each answer explains itself, so no page needs separate help. */
    fun choose(title: String, options: List<Option>, selected: Int, note: String = "", pick: (Int) -> Unit) {
        lateinit var dialog: AlertDialog
        val list = column().apply { setPadding(0, dp(8), 0, 0) }
        if (note.isNotEmpty()) label(list, note, 15f, color = look.textMuted).setPadding(dp(24), 0, dp(24), dp(8))
        options.forEachIndexed { index, option ->
            val art = option.art?.let { kind -> art(80, 45).apply { setImageDrawable(CarScreenArt(kind)) } }
            val (row, heading, detail) = rowShell(list, option.title, option.detail, art)
            row.setPaddingRelative(dp(24), dp(8), dp(24), dp(8))
            row.minimumHeight = dp(56)
            row.asButton(option.title) { dialog.dismiss(); pick(index) }
            Row(row, heading, detail).summary(option.detail)
            row.tick(index == selected)
            if (index == selected) {
                row.isSelected = true
                row.stateDescription = ("Selected. " + option.detail).trim()
            }
        }
        dialog = AlertDialog.Builder(context).setTitle(title)
            .setView(ScrollView(context).apply { addView(list) })
            .setNegativeButton("Cancel", null).show()
    }
}

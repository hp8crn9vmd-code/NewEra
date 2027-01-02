package com.headswap.desk.dex

import com.headswap.desk.ui.Glass
import com.headswap.desk.ui.GlassGround
import com.headswap.desk.ui.drawBehindBars
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.Gravity
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Switch
import android.widget.ScrollView
import android.widget.TextView
import com.headswap.desk.ui.InterfaceDesign
import com.newera.launcher.ui.Sheet
import com.newera.launcher.core.Palette
import com.newera.launcher.ui.Ui

/** One palette for every NewEra screen, so state colors mean the same thing everywhere. */
internal object NewEraPalette {
    val background = InterfaceDesign.BACKGROUND
    val surface = InterfaceDesign.SURFACE
    val surfaceRaised = InterfaceDesign.SURFACE_RAISED
    val outline = InterfaceDesign.OUTLINE
    val textPrimary = InterfaceDesign.TEXT
    val textSecondary = InterfaceDesign.MUTED
    val accent = InterfaceDesign.ACCENT
    val success = InterfaceDesign.SUCCESS
    val warning = InterfaceDesign.WARNING
    val danger = InterfaceDesign.DANGER
    val dangerFill = InterfaceDesign.DANGER_FILL
    /** The track of a switch that is on, dark enough for its light thumb. */
    val successFill = Palette.SUCCESS_FILL
}

/** A button whose disabled look is a uniform fade, independent of its background drawable. */
internal class NewEraButton(context: Context) : Button(context) {
    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.68f
    }
}

/**
 * The building blocks of every NewEra screen on the phone.
 *
 * A page is a title, then cards. A card holds rows that belong together, divided by hairlines; its heading stands
 * above it and its explanation below it. A row says one thing and shows its present value. No cards inside cards,
 * and one filled button per card. The cards are panes of glass before a dark ground.
 */
internal object RowSpace {
    /** Less than this much room, counted in lines of text of the normal size, breaks words in rows that end with a switch. */
    private const val ROOMY_DP = 290
    fun narrow(screenWidthDp: Int, fontScale: Float): Boolean = screenWidthDp > 0 && screenWidthDp / fontScale < ROOMY_DP
}

internal class DesktopSetupViews(private val context: Context, private val whyDimmed: () -> String = { "" }) {
    private fun sayWhyDimmed() {
        val why = whyDimmed()
        if (why.isNotEmpty()) android.widget.Toast.makeText(context, why, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun glass() = Glass(context.resources.displayMetrics.density)
    private val primary = NewEraPalette.textPrimary
    private val secondary = NewEraPalette.textSecondary

    /** Visual weight of a button: one filled action per page, the rest quiet. */
    enum class Emphasis { PRIMARY, SECONDARY, QUIET }

    /** Connection state as the user reads it, independent of the button label. */
    enum class Tone { NEUTRAL, PROGRESS, SUCCESS, WARNING, ATTENTION }

    fun toneColor(tone: Tone) = when (tone) {
        Tone.NEUTRAL -> NewEraPalette.textSecondary
        Tone.PROGRESS -> NewEraPalette.accent
        Tone.WARNING -> NewEraPalette.warning
        Tone.SUCCESS -> NewEraPalette.success
        Tone.ATTENTION -> NewEraPalette.danger
    }

    /** Golos Text in the two weights of the launcher. */
    private val regular = Ui.font(context, false)
    private val strong = Ui.font(context, true)

    fun dp(value: Int) = (context.resources.displayMetrics.density * value + 0.5f).toInt()
    /** On a small phone or with large text the signs give way, so that the words keep whole lines. */
    private val tight = context.resources.configuration.run { RowSpace.narrow(screenWidthDp, fontScale) }
    fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    fun group(parent: LinearLayout): LinearLayout = column().apply { parent.addView(this, LinearLayout.LayoutParams(-1, -2)) }

    private val narrow: Boolean get() = context.resources.configuration.fontScale > 1.15f ||
        context.resources.configuration.screenWidthDp in 1..339

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun ripple(content: android.graphics.drawable.Drawable?) =
        RippleDrawable(ColorStateList.valueOf(Color.argb(45, 255, 255, 255)), content, if (content == null) shape(Color.WHITE, 0) else null)

    fun text(parent: LinearLayout, value: String, size: Float = 14f, bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(if (bold) primary else secondary)
        typeface = if (bold) strong else regular
        setLineSpacing(dp(2).toFloat(), 1f)
        setPadding(0, dp(3), 0, dp(4))
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
    }

    // ---------------------------------------------------------------- page

    fun brand(parent: LinearLayout, size: Int = 56) = ImageView(context).apply {
        setImageBitmap(com.headswap.desk.BrandArtwork.bitmap(resources))
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        parent.addView(this, LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginEnd = dp(12) })
    }

    /** The mark and the title on one line, with room for one control at the end. */
    fun brandHeader(parent: LinearLayout, title: String): LinearLayout {
        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            parent.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        brand(header, 36)
        text(header, title, 26f, true).apply {
            isAccessibilityHeading = true
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        return header
    }

    /** The mark and the name of NewEra in platinum, with room for two controls at the end. The head of a card. */
    fun wordmark(card: LinearLayout): LinearLayout {
        val head = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(sign(com.headswap.desk.R.drawable.ic_mark, InterfaceDesign.PLATINUM), LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(12) })
        head.addView(object : TextView(context) {
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                paint.shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), primary, InterfaceDesign.PLATINUM, android.graphics.Shader.TileMode.CLAMP)
            }
        }.apply {
            text = "NEWERA"
            setTextColor(primary)
            contentDescription = "NewEra"
            textSize = 21f
            letterSpacing = 0.28f
            typeface = strong
            includeFontPadding = false
            maxLines = 1
            // On a small phone or with large text the name gives way, and the controls keep their size.
            setAutoSizeTextTypeUniformWithConfiguration(11, 21, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            isAccessibilityHeading = true
        }, LinearLayout.LayoutParams(0, -2, 1f))
        // The control at the end keeps its whole target and still stands on the edge of the content.
        card.clipToPadding = false
        card.addView(head, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = -dp(8); marginEnd = -dp(12) })
        return head
    }

    /** [value] behind a small sign, as one line that is centered as a whole. */
    fun signed(value: String, icon: Int, color: Int, sizeDp: Int): CharSequence = android.text.SpannableString("\u2002  $value").apply {
        val sign = context.getDrawable(icon)!!.mutate().apply { setTint(color); setBounds(0, 0, dp(sizeDp), dp(sizeDp)) }
        setSpan(android.text.style.ImageSpan(sign, android.text.style.ImageSpan.ALIGN_CENTER), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Back control and page title on one line, for secondary screens. */
    fun pageHeader(parent: LinearLayout, title: String, backLabel: String = "Back", back: () -> Unit): TextView {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            parent.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        iconButton(row, com.headswap.desk.R.drawable.ic_back, backLabel, action = back)
            .apply { (layoutParams as LinearLayout.LayoutParams).marginStart = -dp(12) }
        return text(row, title, 26f, true).apply {
            isAccessibilityHeading = true
            setPadding(dp(4), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
    }

    /** A quiet glyph with a round ripple and a 48 dp target. */
    fun iconButton(parent: LinearLayout, icon: Int, description: String, action: () -> Unit): android.widget.ImageButton =
        android.widget.ImageButton(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(primary)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = description
            tooltipText = description
            background = RippleDrawable(ColorStateList.valueOf(Color.argb(50, 255, 255, 255)), null,
                GradientDrawable().apply { setShape(GradientDrawable.OVAL); setColor(Color.WHITE) })
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { action() }
            parent.addView(this, LinearLayout.LayoutParams(dp(48), dp(48)))
        }

    /** A small dot on a button: something behind it waits for the user. */
    fun attention(button: android.widget.ImageButton, on: Boolean) {
        if ((button.foreground != null) == on) return
        button.foreground = if (on) android.graphics.drawable.LayerDrawable(arrayOf(
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(NewEraPalette.warning) })).apply {
            setLayerGravity(0, Gravity.TOP or Gravity.END); setLayerSize(0, dp(8), dp(8)); setLayerInset(0, 0, dp(9), dp(9), 0)
        } else null
        button.stateDescription = if (on) "Something waits for you there" else null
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

    /** The column of a page, with its margins. */
    fun page(): LinearLayout = column().apply { setPadding(dp(16), dp(8), dp(16), dp(32)) }

    /** Apply real system-bar, cutout and keyboard insets consistently to phone subpages. */
    fun phoneScroll(activity: android.app.Activity, content: LinearLayout): ScrollView {
        activity.window.drawBehindBars()
        return ScrollView(context).apply {
            background = GlassGround()
            isFillViewport = true
            defaultFocusHighlightEnabled = false // Android would shade the whole page after a key press.
            addView(readableWidth(content))
            setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(android.view.WindowInsets.Type.systemBars() or
                    android.view.WindowInsets.Type.ime() or android.view.WindowInsets.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        }
    }

    /** Segmented progress for multi-step flows: done and current steps use the accent color. */
    fun stepper(parent: LinearLayout, labels: List<String>, current: Int) {
        require(current in labels.indices)
        if (narrow) {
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
                background = shape(when {
                    index < current -> NewEraPalette.success
                    index == current -> NewEraPalette.accent
                    else -> NewEraPalette.outline
                }, 2)
            }, LinearLayout.LayoutParams(-1, dp(4)))
            text(cell, label, 13f, index == current).apply {
                if (index < current) setTextColor(NewEraPalette.success)
                setPadding(0, dp(8), 0, 0)
            }
            row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f).apply { if (index > 0) marginStart = dp(8) })
        }
        parent.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(4) })
    }

    // ---------------------------------------------------------------- cards

    /** A heading stands above its card, never inside it. */
    fun caption(parent: LinearLayout, value: String) = text(parent, value, 14f, true).apply {
        setTextColor(secondary)
        setPadding(dp(4), dp(24), dp(4), dp(8))
        isAccessibilityHeading = true
        contentDescription = value
    }

    /** A card for content that is not a list: a state with its action, or a short text. */
    fun section(parent: LinearLayout, heading: String? = null): LinearLayout {
        if (heading != null) caption(parent, heading)
        return column().apply {
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = glass()
            parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = if (heading == null) dp(12) else 0 })
        }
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
        val block = group(parent)
        if (heading != null) caption(block, heading)
        val rows = column().apply {
            background = glass()
            clipToOutline = true
            showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
            dividerDrawable = GradientDrawable().apply { setColor(InterfaceDesign.GLASS_RAISED); setSize(0, maxOf(1, dp(1))) }
            dividerPadding = dp(16)
        }
        block.addView(rows, LinearLayout.LayoutParams(-1, -2).apply { if (heading == null) topMargin = dp(12) })
        val note = text(block, "", 13f).apply { setPadding(dp(16), dp(8), dp(16), 0) }
        return Card(block, rows, note).also { it.footer(footer) }
    }

    /** One sign, one title, one line: what the state is and what to do about it. */
    class Status(val view: LinearLayout, val title: TextView, val detail: TextView, private val sign: ImageView,
        private val progress: ProgressBar, private val ui: DesktopSetupViews) {
        private var shown: List<Any>? = null
        private var opens: (() -> Unit)? = null
        private lateinit var mark: ImageView
        internal fun marked(with: ImageView) { mark = with; mark.visibility = View.GONE }
        /** The page behind what is said, or none. */
        fun leadsTo(label: String, open: (() -> Unit)?) {
            opens = open
            val name = label.takeIf { open != null }
            if (view.tooltipText == name) return
            view.tooltipText = name
            view.setOnClickListener(if (open == null) null else View.OnClickListener { opens?.invoke() })
            view.isClickable = open != null
            view.isFocusable = open != null
            mark.visibility = if (open != null) View.VISIBLE else View.GONE
        }
        fun show(icon: Int, tone: Tone, heading: String, explanation: String, busy: Boolean = false) {
            val next = listOf(icon, tone, busy)
            if (shown != next) {
                shown = next
                val color = ui.toneColor(tone)
                sign.setImageResource(icon)
                sign.imageTintList = ColorStateList.valueOf(color)
                sign.visibility = if (busy) View.INVISIBLE else View.VISIBLE
                progress.visibility = if (busy) View.VISIBLE else View.GONE
            }
            if (title.text.toString() != heading) title.text = heading
            if (detail.text.toString() != explanation) detail.text = explanation
            detail.visibility = if (explanation.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    fun status(parent: LinearLayout): Status {
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        parent.addView(row, LinearLayout.LayoutParams(-1, -2))
        val plate = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(InterfaceDesign.GLASS_RAISED) }
        val holder = android.widget.FrameLayout(context).apply {
            background = plate
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val sign = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        holder.addView(sign, android.widget.FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        val progress = ProgressBar(context).apply {
            visibility = View.GONE
            indeterminateTintList = ColorStateList.valueOf(NewEraPalette.accent)
        }
        holder.addView(progress, android.widget.FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
        val size = dp(if (tight) 44 else 52)
        row.addView(holder, LinearLayout.LayoutParams(size, size).apply { marginEnd = dp(if (tight) 12 else 14) })
        val copy = column()
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        val title = text(copy, "", 20f, true).apply {
            setPadding(0, 0, 0, 0)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val detail = text(copy, "", 14f).apply { setPadding(0, dp(4), 0, 0) }
        return Status(row, title, detail, sign, progress, this).also { it.marked(row.mark(com.headswap.desk.R.drawable.ic_chevron)) }
    }

    /** One step of a way with several: its number until it is done. */
    class StepRow(private val row: Row, private val title: TextView, private val number: TextView, private val check: ImageView,
        private val ui: DesktopSetupViews) {
        fun update(state: ActivationStepsPolicy.State, detail: String) {
            val done = state == ActivationStepsPolicy.State.DONE
            val now = state == ActivationStepsPolicy.State.NOW
            row.summary(if (state == ActivationStepsPolicy.State.LATER) "" else detail)
            number.visibility = if (done) View.INVISIBLE else View.VISIBLE
            check.visibility = if (done) View.VISIBLE else View.INVISIBLE
            number.setTextColor(if (now) InterfaceDesign.foreground(NewEraPalette.accent) else ui.secondary)
            (number.background as GradientDrawable).setColor(if (now) NewEraPalette.accent else InterfaceDesign.GLASS_RAISED)
            title.setTextColor(if (state == ActivationStepsPolicy.State.LATER) ui.secondary else ui.primary)
        }
    }

    fun step(parent: LinearLayout, index: Int, label: String): StepRow {
        val holder = android.widget.FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(14) }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val number = TextView(context).apply {
            text = index.toString()
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = strong
            includeFontPadding = false
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        }
        holder.addView(number, android.widget.FrameLayout.LayoutParams(-1, -1))
        val check = sign(com.headswap.desk.R.drawable.ic_check, NewEraPalette.success)
        holder.addView(check, android.widget.FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        val (row, title, detail) = rowShell(parent, label, "", holder)
        row.minimumHeight = dp(56)
        row.contentDescription = label
        row.isFocusable = true
        return StepRow(Row(row, title, detail), title, number, check, this)
    }

    /** Instructions as numbered steps, each on its own line. */
    fun steps(parent: LinearLayout, vararg steps: String) {
        steps.forEachIndexed { index, step ->
            val row = LinearLayout(context).apply { setPadding(0, dp(8), 0, dp(4)) }
            row.addView(TextView(context).apply {
                text = (index + 1).toString()
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(NewEraPalette.accent)
                typeface = strong
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(InterfaceDesign.GLASS_RAISED) }
            }, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(12) })
            val copy = column()
            row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
            text(copy, step, 15f).setTextColor(primary)
            parent.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
    }

    // ---------------------------------------------------------------- buttons

    fun button(parent: LinearLayout, label: String, emphasis: Emphasis = Emphasis.SECONDARY, action: () -> Unit): Button = NewEraButton(context).apply {
        text = label
        isAllCaps = false
        textSize = if (emphasis == Emphasis.PRIMARY) 17f else 15f
        typeface = strong
        minHeight = dp(if (emphasis == Emphasis.PRIMARY) 56 else 48)
        stateListAnimator = null
        setSingleLine(false)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        backgroundTintList = null
        setEmphasis(emphasis)
        setOnClickListener { action() }
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (emphasis == Emphasis.PRIMARY) 16 else 8) })
    }

    /** More room above a button that stands directly under a [status]. */
    fun Button.underStatus() = apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(16) }

    /** Restyles a button in place; [fill] overrides the primary color (e.g. red for Disconnect). */
    fun Button.setEmphasis(emphasis: Emphasis, fill: Int? = null) {
        val color = when (emphasis) {
            Emphasis.PRIMARY -> fill ?: NewEraPalette.accent
            Emphasis.SECONDARY -> InterfaceDesign.GLASS_RAISED
            Emphasis.QUIET -> Color.TRANSPARENT
        }
        // Disabled state is shown by NewEraButton's alpha, so the fill never depends on drawable state.
        background = RippleDrawable(ColorStateList.valueOf(Color.argb(50, 255, 255, 255)), shape(color, InterfaceDesign.RADIUS_DP), shape(Color.WHITE, InterfaceDesign.RADIUS_DP))
        setTextColor(when (emphasis) {
            Emphasis.PRIMARY -> InterfaceDesign.foreground(color)
            Emphasis.SECONDARY -> primary
            Emphasis.QUIET -> NewEraPalette.accent
        })
    }

    /** Two side-by-side buttons, e.g. Back and Close at the bottom of a wizard. */
    fun buttonRow(parent: LinearLayout): LinearLayout = LinearLayout(context).apply {
        orientation = if (narrow) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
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
            set(value) { if (view.isEnabled != value) { view.isEnabled = value; view.alpha = if (value) 1f else 0.6f } }
    }

    private fun rowShell(parent: LinearLayout, label: String, summary: String, leading: View?): Triple<LinearLayout, TextView, TextView> {
        val row = object : LinearLayout(context) {
            // A dimmed row takes no tap, so a tap on it says why instead of nothing.
            override fun onInterceptTouchEvent(event: android.view.MotionEvent) = !isEnabled || super.onInterceptTouchEvent(event)
            @android.annotation.SuppressLint("ClickableViewAccessibility") // The reason also stands below the card.
            override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
                if (isEnabled) return super.onTouchEvent(event)
                if (event.actionMasked == android.view.MotionEvent.ACTION_UP) sayWhyDimmed()
                return true
            }
        }.apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPaddingRelative(dp(16), dp(10), dp(16), dp(10))
        }
        if (leading != null) row.addView(leading)
        val copy = column().apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        val title = text(copy, label, 16f, true).apply { setPadding(0, 0, 0, 0); typeface = regular }
        val detail = text(copy, summary, 14f).apply { setPadding(0, dp(2), 0, 0) }
        parent.addView(row, LinearLayout.LayoutParams(-1, -2))
        return Triple(row, title, detail)
    }

    /** The sign of a row, on a plate of its own so that signs of any shape line up. The plate is always neutral. */
    private fun plate(icon: Int, color: Int = NewEraPalette.accent) = sign(icon, color).apply {
        background = shape(InterfaceDesign.GLASS_RAISED, if (tight) 10 else 13)
        dp(if (tight) 7 else 9).let { setPadding(it, it, it, it) }
        val size = dp(if (tight) 32 else 40)
        layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = dp(if (tight) 10 else 14) }
    }

    private fun sign(icon: Int, color: Int) = ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(color)
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun LinearLayout.asButton(label: String, action: () -> Unit) {
        isClickable = true
        isFocusable = true
        contentDescription = label
        background = ripple(null)
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        }
        setOnClickListener { action() }
    }

    private fun LinearLayout.mark(icon: Int): ImageView = sign(icon, secondary).also {
        it.layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginStart = dp(12) }
        addView(it)
    }

    /** Opens another page. */
    fun navigation(parent: LinearLayout, label: String, summary: String = "", icon: Int? = null, action: () -> Unit): Row {
        val (row, title, detail) = rowShell(parent, label, summary, icon?.let { plate(it) })
        row.asButton(label, action)
        row.mark(com.headswap.desk.R.drawable.ic_chevron)
        return Row(row, title, detail).also { it.summary(summary) }
    }

    /** Opens a list of values; the row shows the present one. */
    fun choice(parent: LinearLayout, label: String, icon: Int? = null, action: () -> Unit): Row {
        val (row, title, detail) = rowShell(parent, label, "", icon?.let { plate(it) })
        row.asButton(label, action)
        row.mark(com.headswap.desk.R.drawable.ic_expand)
        return Row(row, title, detail).also { it.summary("") }
    }

    /** Does something at once, such as adding an app or sending a log. */
    fun action(parent: LinearLayout, label: String, summary: String = "", icon: Int? = null, action: () -> Unit): Row {
        val (row, title, detail) = rowShell(parent, label, summary, icon?.let { plate(it) })
        row.asButton(label, action)
        return Row(row, title, detail).also { it.summary(summary) }
    }

    /** A name and its value, only to read. */
    fun info(parent: LinearLayout, label: String): Row {
        val (row, title, detail) = rowShell(parent, label, "", null)
        row.contentDescription = label
        row.isScreenReaderFocusable = true
        return Row(row, title, detail)
    }

    /** Something to read, not to tap: a short name and what it means. */
    fun note(parent: LinearLayout, title: String, text: String) {
        val block = column().apply { setPadding(dp(16), dp(12), dp(16), dp(12)) }
        parent.addView(block, LinearLayout.LayoutParams(-1, -2))
        if (title.isNotEmpty()) text(block, title, 15f, true).setPadding(0, 0, 0, 0)
        if (text.isNotEmpty()) text(block, text, 14f).setPadding(0, if (title.isEmpty()) 0 else dp(4), 0, 0)
    }

    /** An installed app with its own icon. Without an [action] the row only carries the [control]s at its end. */
    fun app(parent: LinearLayout, label: String, summary: String = "", icon: android.graphics.drawable.Drawable?,
        action: (() -> Unit)? = null): Row {
        val art = ImageView(context).apply {
            setImageDrawable(icon)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) }
        }
        val (row, title, detail) = rowShell(parent, label, summary, art)
        if (action != null) { row.asButton(label, action); row.mark(com.headswap.desk.R.drawable.ic_expand) }
        else {
            row.setPaddingRelative(dp(16), dp(8), dp(4), dp(8))
            row.contentDescription = label
        }
        return Row(row, title, detail).also { it.summary(summary) }
    }

    /** One place on a page of the car screen. */
    class Place(val view: LinearLayout, private val art: ImageView, private val name: TextView) {
        /** [label] is empty while the place is free. */
        fun show(icon: android.graphics.drawable.Drawable, label: String, free: String) {
            art.setImageDrawable(icon)
            if (name.text.toString() != label) name.text = label
            name.visibility = if (label.isEmpty()) View.GONE else View.VISIBLE // The plus of a free place stands in its middle.
            view.stateDescription = label.ifEmpty { free }
        }
        var enabled: Boolean
            get() = view.isEnabled
            set(value) { view.isEnabled = value; view.alpha = if (value) 1f else 0.6f }
    }

    /** The places of a page as they stand on the car screen, so that nobody has to translate words into places. */
    fun places(parent: LinearLayout, labels: List<String>, columns: Int, action: (Int) -> Unit): List<Place> {
        val table = column().apply { setPadding(dp(10), dp(10), dp(10), dp(10)) }
        parent.addView(table, LinearLayout.LayoutParams(-1, -2))
        return labels.chunked(columns).flatMapIndexed { row, names ->
            // All places of a row are as tall as the one with the longest name.
            val line = LinearLayout(context).apply { isBaselineAligned = false }
            table.addView(line, LinearLayout.LayoutParams(-1, -2))
            names.mapIndexed { column, label ->
                val art = ImageView(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
                val cell = column().apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(12), dp(8), dp(10))
                    asButton(label) { action(row * columns + column) }
                    background = ripple(shape(InterfaceDesign.GLASS_RAISED, 16))
                    addView(art, LinearLayout.LayoutParams(dp(44), dp(44)))
                }
                val name = text(cell, "", 13f).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    setTextColor(NewEraPalette.textPrimary)
                    setPadding(0, dp(8), 0, 0)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                // As tall with a name as without one.
                cell.minimumHeight = maxOf(dp(96), cell.paddingTop + dp(44) + name.paddingTop + name.lineHeight + cell.paddingBottom + dp(2))
                line.addView(cell, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
                Place(cell, art, name)
            }
        }
    }

    /** A small control at the end of a row, such as Remove. */
    fun control(row: Row, icon: Int, description: String, action: () -> Unit): android.widget.ImageButton =
        iconButton(row.view, icon, description, action).apply {
            imageTintList = ColorStateList.valueOf(secondary)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

    /** The car screen as a small picture beside its name. */
    fun screenChoice(parent: LinearLayout, action: () -> Unit): ScreenRow {
        val art = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(54)).apply { marginEnd = dp(16) }
        }
        val (row, title, detail) = rowShell(parent, "", "", art)
        row.asButton("", action)
        return ScreenRow(Row(row, title, detail), art, row.mark(com.headswap.desk.R.drawable.ic_expand))
    }

    /** The present car screen, as large as the page: a picture, its name and a word that changes it. */
    fun carScreen(parent: LinearLayout, action: () -> Unit): ScreenRow {
        val art = object : ImageView(context) {
            override fun onMeasure(width: Int, height: Int) {
                val space = MeasureSpec.getSize(width)
                setMeasuredDimension(space, space * 9 / 16)
            }
        }.apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        parent.addView(art, LinearLayout.LayoutParams(-1, -2))
        val (row, title, detail) = rowShell(parent, "", "", null)
        row.setPaddingRelative(0, dp(10), 0, dp(2))
        row.minimumHeight = dp(56)
        row.asButton("", action)
        art.setOnClickListener { if (row.isEnabled) row.performClick() }
        row.addView(TextView(context).apply {
            text = "Change"
            textSize = 15f
            typeface = strong
            gravity = Gravity.CENTER
            minHeight = dp(36)
            setPadding(dp(16), 0, dp(16), 0)
            setTextColor(NewEraPalette.accent)
            background = shape(InterfaceDesign.GLASS_RAISED, 18)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) }
        })
        return ScreenRow(Row(row, title, detail), art, null)
    }

    class ScreenRow(val row: Row, private val art: ImageView, private val mark: ImageView?) {
        fun show(name: String, detail: String, kind: CarScreenArt.Kind) {
            row.title(name); row.summary(detail)
            if ((art.drawable as? CarScreenArt)?.kind != kind) art.setImageDrawable(CarScreenArt(kind))
        }
        /** In a list of screens: whether this is the chosen one. */
        fun chosen(yes: Boolean) {
            if (mark == null) return
            mark.setImageResource(com.headswap.desk.R.drawable.ic_check)
            mark.imageTintList = ColorStateList.valueOf(NewEraPalette.success)
            mark.visibility = if (yes) View.VISIBLE else View.INVISIBLE
            row.view.isSelected = yes
        }
    }

    /** What Android allows. The end of the row says it in a word, and a tap opens Android's own page. */
    class PermissionRow(private val row: Row, private val word: TextView, private val check: ImageView, private val ui: DesktopSetupViews) {
        val view: View get() = row.view
        fun update(granted: Boolean?, detail: String, required: Boolean = true) {
            row.summary(detail)
            check.visibility = if (granted == true) View.VISIBLE else View.GONE
            word.visibility = if (granted == true) View.GONE else View.VISIBLE
            val ask = if (granted == null) "Check" else "Allow"
            if (word.text.toString() != ask) word.text = ask
            val color = if (granted == false && required) NewEraPalette.warning else NewEraPalette.accent
            if (word.currentTextColor != color) word.setTextColor(color)
            view.stateDescription = (when (granted) {
                true -> "Access granted. "
                false -> if (required) "No access. " else "Not enabled; optional. "
                null -> "Check in Android. "
            }) + detail
        }
    }

    fun permission(parent: LinearLayout, label: String, action: () -> Unit): PermissionRow {
        val (row, title, detail) = rowShell(parent, label, "", null)
        row.asButton(label, action)
        val word = TextView(context).apply {
            textSize = 15f
            typeface = strong
            gravity = Gravity.CENTER
            minHeight = dp(36)
            setPadding(dp(16), 0, dp(16), 0)
            background = shape(InterfaceDesign.GLASS_RAISED, 18)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) }
        }
        row.addView(word)
        val check = row.mark(com.headswap.desk.R.drawable.ic_check).apply { imageTintList = ColorStateList.valueOf(NewEraPalette.success) }
        return PermissionRow(Row(row, title, detail), word, check, this)
    }

    class Toggle(val row: LinearLayout, val control: Switch, private val label: String, private val detail: TextView) {
        fun visible(show: Boolean) { (if (show) View.VISIBLE else View.GONE).let { if (row.visibility != it) row.visibility = it } }
        fun setEnabled(enabled: Boolean) {
            control.isEnabled = enabled
            row.isEnabled = enabled
            row.alpha = if (enabled) 1f else 0.6f
        }
        fun summary(value: String) {
            if (detail.text.toString() != value) detail.text = value
            detail.visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
            // The switch speaks for the whole row.
            val spoken = if (value.isEmpty()) label else "$label. $value"
            if (control.contentDescription != spoken) control.contentDescription = spoken
        }
    }

    fun toggle(parent: LinearLayout, label: String, checked: Boolean, summary: String = "", icon: Int? = null,
        change: (Boolean) -> Unit): Toggle {
        val (row, _, detail) = rowShell(parent, label, summary, icon?.let { plate(it) })
        val control = Switch(context).apply {
            contentDescription = label
            showText = false
            gravity = Gravity.CENTER
            minHeight = dp(48)
            switchMinWidth = dp(SWITCH_WIDTH)
            switchPadding = 0
            thumbTextPadding = 0
            trackDrawable = switchPart(dp(SWITCH_WIDTH), 0, NewEraPalette.successFill, NewEraPalette.outline)
            thumbDrawable = switchPart(dp(SWITCH_HEIGHT), dp(4), Color.WHITE, NewEraPalette.textPrimary)
            isChecked = checked
            setOnCheckedChangeListener { _, on -> change(on) }
        }
        row.addView(control, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) })
        row.background = ripple(null)
        row.setOnClickListener { if (control.isEnabled) control.performClick() }
        row.isFocusable = false
        row.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        return Toggle(row, control, label, detail).also { it.summary(summary) }
    }

    /** The track or the thumb of a switch, drawn here so that it looks the same on every phone. */
    private fun switchPart(width: Int, inset: Int, on: Int, off: Int) = android.graphics.drawable.StateListDrawable().apply {
        // A layer keeps its inset to itself. An InsetDrawable reports it, and the switch then moves the track by it.
        fun pill(color: Int) = android.graphics.drawable.LayerDrawable(arrayOf(GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(SWITCH_HEIGHT) / 2f
            setSize(width - 2 * inset, dp(SWITCH_HEIGHT) - 2 * inset)
        })).apply { setLayerInset(0, inset, inset, inset, inset) }
        addState(intArrayOf(android.R.attr.state_checked), pill(on))
        addState(intArrayOf(), pill(off))
    }

    /** Something to know or do, one line with a tap, and a cross where it can wait for good. */
    fun notice(parent: LinearLayout, icon: Int, tone: Tone, dismiss: (() -> Unit)?, action: () -> Unit): Row {
        val sign = plate(icon, toneColor(tone))
        val (row, title, detail) = rowShell(parent, "", "", sign)
        row.asButton("", action)
        if (dismiss == null) row.mark(com.headswap.desk.R.drawable.ic_chevron)
        else {
            row.setPaddingRelative(dp(16), dp(8), dp(4), dp(8))
            iconButton(row, com.headswap.desk.R.drawable.ic_close, "Hide", dismiss)
                .apply { imageTintList = ColorStateList.valueOf(secondary); setPadding(dp(14), dp(14), dp(14), dp(14)) }
        }
        return Row(row, title, detail)
    }

    // ---------------------------------------------------------------- in a dialog

    fun dialogColumn(): LinearLayout = column().apply { setPadding(dp(24), dp(8), dp(24), 0) }

    /** One line to type in, large enough for a finger. */
    fun field(hint: String) = EditText(context).apply {
        this.hint = hint
        typeface = regular
        textSize = 18f
        minHeight = dp(56)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        setTextColor(primary)
        setHintTextColor(secondary)
        fun frame(stroke: Int, color: Int) = shape(InterfaceDesign.GLASS_RAISED, 16).apply { setStroke(dp(stroke), color) }
        background = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), frame(2, NewEraPalette.accent))
            addState(intArrayOf(), frame(1, NewEraPalette.outline))
        }
        // Fields below each other keep a distance of their own.
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
        setSingleLine(true)
    }

    /** A line of a list of apps: the icon, then the name. */
    fun appLine() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(60)
        setPaddingRelative(dp(24), dp(8), dp(24), dp(8))
        addView(ImageView(context), LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(16) })
        text(this, "", 17f).apply { setTextColor(primary); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
    }

    /** One answer of a list, with a line that says what it means and, for a car screen, its picture. */
    class Option(val title: String, val detail: String = "", val art: CarScreenArt.Kind? = null)

    /** A single choice where each answer explains itself, so no page needs separate help. */
    fun choose(title: String, options: List<Option>, selected: Int, note: String = "", pick: (Int) -> Unit) {
        Sheet.Builder(context).setTitle(title).setMessage(note)
            .setChoices(options.map { option ->
                Sheet.Item(option.title, option.detail).apply { option.art?.let { picture(CarScreenArt(it), 112, 63) } }
            }, selected) { _, index -> pick(index) }
            .setNegativeButton("Cancel", null).show()
    }

    private companion object { const val SWITCH_WIDTH = 52; const val SWITCH_HEIGHT = 30 }
}

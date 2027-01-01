package com.headswap.desk.phone

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.headswap.desk.R
import com.headswap.desk.ui.InterfaceDesign
import com.newera.launcher.ui.Ui
import com.newera.launcher.R as LauncherR

/**
 * Favorites, recent calls, contacts, the keypad and the mailbox, each on a page of its own, as on the phones people know:
 * a large title, the search below it, and one bar at the lower edge that leads everywhere. The keypad comes only when
 * somebody asks for it. On a wide screen the head of the page needs fewer lines, so that more of the list is seen.
 */
@SuppressLint("ViewConstructor")
internal class PhonePage(private val activity: Activity, private val look: PhoneLook, private val data: PhoneData, private val host: Host) : FrameLayout(activity) {
    interface Host {
        fun call(number: String, name: String)
        /** One number is called at once, several are offered. */
        fun call(person: Person)
        fun options()
        fun allowOnPhone()
        fun editingChanged()
        fun turnOnBluetooth()
        /** Which calls the list shows. */
        fun choose(now: CallHistory.Show, chosen: (CallHistory.Show) -> Unit)
        /** null: all of them. Somebody still has to confirm it. */
        fun delete(calls: List<PastCall>?, whose: String)
        fun callMailbox()
    }

    enum class Tab(val title: String, val icon: Int) {
        FAVORITES("Favorites", R.drawable.phone_tab_favorites), RECENTS("Recents", R.drawable.phone_tab_recents),
        CONTACTS("Contacts", R.drawable.phone_tab_contacts), KEYPAD("Keypad", R.drawable.phone_tab_keypad),
        VOICEMAIL("Voicemail", R.drawable.phone_tab_voicemail)
    }
    /** LINE: one line above the list, where there is width for it or no height for more. TALL: higher than wide. */
    private enum class Form { TALL, WIDE, LINE }

    private sealed interface Row
    private class Heading(val text: String) : Row
    private class Recent(val call: RecentCall) : Row
    private class Contact(val person: Person, val letter: String) : Row
    private class Found(val match: PhoneBook.Match) : Row
    private class Number(val person: Person?, val number: PersonNumber) : Row
    private class Past(val call: PastCall) : Row

    var tab = Tab.RECENTS
        private set
    private var show = CallHistory.Show.ALL
    /** A tap on a call deletes it. */
    private var removing = false
    /** Somebody whose numbers and calls are shown, or a number without a name. */
    private var shown: Shown? = null
    private data class Shown(val person: Person?, val number: String)
    private var digits = ""
    private var form = Form.WIDE
    private var rows: List<Row> = emptyList()
    private val positions = HashMap<String, Int>()

    private val tabs = TabBar(activity, look, Tab.entries, ::open)
    private val edit = word("Edit") { edit() }
    private val clearAll = word("Clear all") { host.delete(null, "") }
    private val segments = Segments(activity, look, listOf("All", "Missed")) { show(if (it == 1) CallHistory.Show.MISSED else CallHistory.Show.ALL) }
    private val filter = round(R.drawable.phone_filter, "Choose which calls are shown") { host.choose(show, ::show) }
    private val more = round(LauncherR.drawable.nl_more, "Phone options") { host.options() }
    @SuppressLint("RtlHardcoded")
    private val title = look.text(34f, strong = true).apply { gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL }
    private val field = SearchField(activity, look, { requestFocus() }) { refresh(top = true); host.editingChanged() }
    /** One of them is shown while calls are not heard in the car: below the head, in it, or beside the keys. */
    private val bluetooth = BluetoothOffer(activity, look, BluetoothOffer.Size.SENTENCE) { host.turnOnBluetooth() }
    private val bluetoothWord = BluetoothOffer(activity, look, BluetoothOffer.Size.WORD) { host.turnOnBluetooth() }
    private val bluetoothShort = BluetoothOffer(activity, look, BluetoothOffer.Size.SHORT) { host.turnOnBluetooth() }
    private val bluetoothPerson = BluetoothOffer(activity, look, BluetoothOffer.Size.WORD) { host.turnOnBluetooth() }
    private var handsFree = HandsFree.State.CONNECTED
    private val header = Header()
    private val personTitle = look.text(28f, strong = true)
    private val personHeader = look.row().apply {
        addView(round(LauncherR.drawable.nl_back, "Back to the list") { back() }, LinearLayout.LayoutParams(look.dp(BAR), -1))
        addView(personTitle, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = look.dp(16); marginEnd = look.dp(10) })
        addView(bluetoothPerson, LinearLayout.LayoutParams(-2, -1))
    }

    private fun word(text: String, action: () -> Unit): TextView = look.text(17.5f).apply {
        this.text = text
        contentDescription = text
        gravity = Gravity.CENTER
        isFocusable = true
        setPadding(look.dp(20), 0, look.dp(20), 0)
        background = look.pressableGlass(PhoneLook.SMALL)
        foreground = look.ring(PhoneLook.SMALL)
        Ui.asButton(this, null)
        setOnClickListener { action() }
    }
    private fun round(icon: Int, label: String, action: () -> Unit) = look.button(icon, label, 16, action).apply {
        background = look.pressableGlass(PhoneLook.SMALL)
        foreground = look.ring(PhoneLook.SMALL)
    }

    /** What stands above the list. Each form puts the same things into as few lines as it can. */
    private inner class Header : ViewGroup(activity) {
        init { layoutDirection = View.LAYOUT_DIRECTION_LTR; for (view in listOf(edit, clearAll, segments, filter, more, title, field, bluetoothWord)) addView(view) }

        /** Returns the height. */
        private fun place(width: Int, put: (View, Int, Int, Int, Int) -> Unit): Int {
            val row = look.dp(BAR); val gap = look.dp(10)
            fun wide(view: View): Int {
                view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(row, MeasureSpec.EXACTLY))
                return view.measuredWidth
            }
            if (field.active) { put(field, 0, 0, width, row); return row }
            val last = listOf(clearAll, filter, more).first { it.visibility == View.VISIBLE }
            val lastWide = if (last === clearAll) wide(last) else row
            val recents = segments.visibility == View.VISIBLE
            val titled = title.visibility == View.VISIBLE
            put(last, width - lastWide, 0, lastWide, row)
            val offer = bluetoothWord.visibility == View.VISIBLE
            if (!recents) {
                // Title, search and options: one line, or two where it is narrow.
                val titleWide = if (form == Form.TALL) width - lastWide - gap else wide(title).coerceAtMost(width / 3)
                put(title, 0, 0, titleWide, row)
                if (field.visibility != View.VISIBLE) return row
                if (form == Form.TALL) { put(field, 0, row + gap, width, row); return 2 * row + gap }
                val from = titleWide + 2 * gap
                var to = width - lastWide - gap
                if (offer) { to -= wide(bluetoothWord); put(bluetoothWord, to, 0, wide(bluetoothWord), row); to -= gap }
                put(field, from, 0, (to - from).coerceAtLeast(0), row)
                return row
            }
            val editWide = if (edit.visibility == View.VISIBLE) wide(edit) else 0
            val both = wide(segments)
            if (form == Form.LINE) {
                // Everything in one line, so that the list keeps the rest. Without room the bar below still names the page.
                val from = if (titled) wide(title) + 2 * gap else 0
                var to = width - lastWide - gap
                if (titled) put(title, 0, 0, from - 2 * gap, row)
                if (editWide > 0) { to -= editWide; put(edit, to, 0, editWide, row); to -= gap }
                to -= both
                put(segments, to, 0, both, row)
                if (offer) { to -= gap + wide(bluetoothWord); put(bluetoothWord, to, 0, wide(bluetoothWord), row) }
                put(field, from, 0, (to - gap - from).coerceAtLeast(0), row)
                return row
            }
            if (editWide > 0) put(edit, 0, 0, editWide, row)
            // In the middle, or as near to it as its neighbours allow.
            put(segments, ((width - both) / 2).coerceIn(if (editWide > 0) editWide + gap else 0, (width - lastWide - gap - both).coerceAtLeast(editWide)), 0, both, row)
            val second = row + gap
            if (form == Form.TALL) {
                put(title, 0, second, width, row)
                put(field, 0, second + row, width, row)
                return second + 2 * row
            }
            val titleWide = if (titled) wide(title).coerceAtMost(width / 2) + 2 * gap else 0
            put(title, 0, second, (titleWide - 2 * gap).coerceAtLeast(0), row)
            put(field, titleWide, second, width - titleWide, row)
            return second + row
        }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val width = MeasureSpec.getSize(widthSpec)
            setMeasuredDimension(width, place(width) { view, _, _, w, h ->
                view.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)) })
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            place(r - l) { view, x, y, w, h ->
                view.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
                view.layout(x, y, x + w, y + h)
            }
        }
    }

    private val letter = look.text(54f, strong = true).apply {
        gravity = Gravity.CENTER
        background = look.raised(26f)
        shown(false)
    }
    private val letters = LetterBar(activity, look) { at, sliding ->
        letter.text = at
        letter.shown(sliding)
        positions[at]?.let { list.setSelection(it) }
    }
    private val adapter = Rows()
    private var lineFrom = -1
    /** The line between two rows begins where their words do. */
    private fun lines(from: Int) {
        if (lineFrom == from) return
        lineFrom = from
        list.divider = android.graphics.drawable.InsetDrawable(android.graphics.drawable.ColorDrawable(look.colors.outline()), look.dp(from), 0, 0, 0).apply { alpha = 110 }
        list.dividerHeight = maxOf(1, look.dp(1) / 2)
    }
    private val list = ListView(activity).apply {
        clipToPadding = false
        selector = ringOnly()
        isDrawSelectorOnTop = true
        adapter = this@PhonePage.adapter
        contentDescription = "Calls and contacts"
        Ui.thinScrollBar(this, look.colors)
        setOnItemClickListener { _, _, position, _ -> rows.getOrNull(position)?.let(::tap) }
        setOnItemLongClickListener { _, _, position, _ -> rows.getOrNull(position)?.let(::details) ?: false }
    }
    private val emptyTitle = look.text(24f, strong = true).apply { maxLines = 2; gravity = Gravity.CENTER }
    private val emptyText = look.text(17f, color = look.colors.textMuted()).apply { maxLines = 4; gravity = Gravity.CENTER; setLineSpacing(0f, 1.15f) }
    private val allow = look.action(R.drawable.ic_shield, "Allow on the phone", look.colors.accent(), 18f) { host.allowOnPhone() }
    private val mailbox = look.action(R.drawable.phone_answer, "Call voicemail", PhoneLook.ANSWER, 18f) { host.callMailbox() }
    private val empty = look.column().apply {
        gravity = Gravity.CENTER
        addView(emptyTitle, LinearLayout.LayoutParams(-1, -2))
        addView(emptyText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(8) })
        for (button in listOf(allow, mailbox)) addView(button, LinearLayout.LayoutParams(-2, look.dp(60)).apply { topMargin = look.dp(16); gravity = Gravity.CENTER_HORIZONTAL })
    }
    /** The rows fade where the bar lies above them, so that its words stand alone. */
    private val shade = View(activity).apply {
        background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,
            intArrayOf(look.colors.bg(), look.colors.bg() and 0xffffff or (0xd9 shl 24), look.colors.bg() and 0xffffff))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val body = FrameLayout(activity).apply {
        addView(list, LayoutParams(-1, -1))
        addView(letters, LayoutParams(look.dp(40), -1, Gravity.RIGHT))
        addView(empty, LayoutParams(-1, -1))
        addView(letter, LayoutParams(look.dp(104), look.dp(104), Gravity.CENTER))
    }
    private val typedText = look.text(30f, strong = true).apply {
        gravity = Gravity.CENTER
        textDirection = View.TEXT_DIRECTION_LTR
        ellipsize = TextUtils.TruncateAt.START // The digits typed last count.
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val erase = look.button(R.drawable.phone_backspace, "Delete the last digit", 17) { type(digits.dropLast(1)) }.apply {
        setOnLongClickListener { type(""); true }
    }
    private val guess = look.text(17f, color = look.colors.textMuted()).apply { gravity = Gravity.CENTER }
    private val keypad = KeypadView(activity, look, arabic(), { type(digits + it) }) { sign, typed ->
        // Held, 0 is the plus of another country.
        (sign == '0' && digits == if (typed) "0" else "").also { if (it) type("+") }
    }.apply { call = look.action(R.drawable.phone_answer, "Call", PhoneLook.ANSWER) { dial() } }
    private val displayBar = look.row().apply {
        addView(View(activity), LinearLayout.LayoutParams(look.dp(60), 1))
        addView(look.column().apply {
            gravity = Gravity.CENTER
            addView(typedText, LinearLayout.LayoutParams(-1, -2))
            addView(guess, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(4) })
        }, LinearLayout.LayoutParams(0, -1, 1f))
        addView(erase, LinearLayout.LayoutParams(look.dp(60), -1))
    }
    private val beside = look.column().apply {
        addView(displayBar, LinearLayout.LayoutParams(-1, look.dp(76)))
        addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(bluetoothShort, LinearLayout.LayoutParams(-1, look.dp(52)).apply { topMargin = look.dp(8) })
    }
    private val panes = look.row().apply { gravity = Gravity.TOP; addView(beside); addView(keypad) }
    private val content = look.column().apply {
        addView(header, LinearLayout.LayoutParams(-1, -2))
        addView(personHeader, LinearLayout.LayoutParams(-1, look.dp(BAR)))
        addView(bluetooth, LinearLayout.LayoutParams(-1, look.dp(52)).apply { topMargin = look.dp(10) })
        addView(panes, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = look.dp(6) })
    }

    val editing get() = field.isEditing

    init {
        setBackgroundColor(look.colors.bg())
        isClickable = true // What lies below must not feel the finger.
        isFocusableInTouchMode = true
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        addView(content, LayoutParams(-1, -1))
        addView(shade)
        addView(tabs, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB -> if (r - l != oldR - oldL || b - t != oldB - oldT) post(::arrange) }
        arrange()
        type("")
    }

    /** The selector of a list shows only what the knob chose. A finger sees the row itself answer. */
    private fun ringOnly() = android.graphics.drawable.StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), android.graphics.drawable.ColorDrawable(0))
        addState(intArrayOf(), Ui.rounded(0, look.dp(18).toFloat()).apply { setStroke(look.dp(3), look.colors.accent()) })
    }

    private fun arabic() = resources.configuration.locales.let { all -> (0 until all.size()).any { all[it].language == "ar" } } ||
        android.content.res.Resources.getSystem().configuration.locales.let { all -> (0 until all.size()).any { all[it].language == "ar" } }

    private var edge = 0
    /** What the bar covers at the lower end of a list. */
    private var covered = 0
    private var little = false
    private var contentWide = 0

    private fun arrange() {
        val width = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val height = height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        little = look.dpOf(height) < 430
        edge = look.dp(if (little) 10 else 14)
        val bar = look.dp(if (little) 68 else 78)
        covered = bar + 2 * edge
        // Beyond this width a name and its time would stand too far apart.
        contentWide = minOf(width - 2 * edge, look.dp(MOST_WIDE))
        form = when {
            width <= height * 9 / 10 || look.dpOf(width) < 600 -> Form.TALL
            look.dpOf(height) < 560 || look.dpOf(contentWide) >= 900 -> Form.LINE
            else -> Form.WIDE
        }
        content.layoutParams = LayoutParams(contentWide, -1, Gravity.CENTER_HORIZONTAL).apply { topMargin = edge }
        tabs.layoutParams = LayoutParams(minOf(width - 2 * edge, look.dp(680)), bar, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = edge }
        title.textSize = if (little) 28f else 34f
        shade.layoutParams = LayoutParams(-1, covered + look.dp(20), Gravity.BOTTOM)
        refresh()
    }

    // ---------------------------------------------------------------- what the driver does

    fun open(which: Tab) {
        val again = tab == which && shown == null && !field.active
        tab = which
        shown = null
        removing = false
        if (!field.close()) refresh(top = !again)
        if (again) list.smoothScrollToPosition(0)
    }

    /** Words of the driver, or a part of a name from the voice. */
    fun find(words: String) {
        shown = null
        removing = false
        if (tab == Tab.KEYPAD || tab == Tab.VOICEMAIL) tab = Tab.CONTACTS
        field.search(words)
    }

    fun enter(number: String) {
        open(Tab.KEYPAD)
        type(number)
    }

    private fun show(which: CallHistory.Show) { show = which; removing = false; refresh(top = true) }

    private fun edit() {
        if (!removing && !data.mayDeleteCalls) { host.allowOnPhone(); return }
        removing = !removing
        refresh()
    }

    fun dismissInput() = field.dismissInput()

    /** False when nothing is left to go back to. */
    fun back(): Boolean {
        when {
            shown != null -> { shown = null; refresh() }
            removing -> { removing = false; refresh() }
            field.active -> field.close()
            tab == Tab.KEYPAD && digits.isNotEmpty() -> type("")
            tab != Tab.RECENTS -> open(Tab.RECENTS)
            show != CallHistory.Show.ALL -> show(CallHistory.Show.ALL)
            else -> return false
        }
        return true
    }

    /** Opened again, the page begins with the recent calls. */
    fun reset() {
        show = CallHistory.Show.ALL
        type("")
        open(Tab.RECENTS)
        list.setSelection(0)
    }

    private fun type(next: String) {
        if (next.length > MOST_DIGITS) return
        val changed = digits != next
        digits = next
        val typed = next.isNotEmpty()
        typedText.text = if (typed) data.readable(next) else "Enter number"
        typedText.setTextColor(if (typed) look.colors.text() else look.colors.textMuted())
        typedText.typeface = if (typed) Ui.font(activity, true) else Typeface.create(Ui.font(activity, false), Typeface.NORMAL)
        typedText.setTextSize(TypedValue.COMPLEX_UNIT_SP, when { !typed -> 21f; next.length > 14 -> 24f; else -> 33f })
        erase.visibility = if (typed) View.VISIBLE else View.INVISIBLE
        val person = if (typed) data.book.find(next)?.first else null
        guess.text = person?.name.orEmpty()
        guess.shown(person != null)
        keypad.call?.alpha = if (next.any { it.isDigit() }) 1f else .45f
        if (changed) { if (typed) shown = null; refresh(top = true) }
    }

    /** With no digits it brings back the number that was called last, as phones do. */
    private fun dial() {
        if (digits.none(Char::isDigit)) {
            data.calls.firstOrNull { it.kind == PastCall.Kind.OUTGOING && !it.hidden }?.let { type(PhoneText.number(it.number)) }
            return
        }
        val number = digits
        host.call(number, data.book.find(number)?.first?.name.orEmpty())
    }

    fun clearDigits() = type("")

    fun refreshHandsFree() {
        handsFree = HandsFree.status(activity).state
        for (offer in listOf(bluetooth, bluetoothWord, bluetoothShort, bluetoothPerson)) offer.show(handsFree == HandsFree.State.OFF)
        offerBluetooth()
    }

    private fun offerBluetooth() {
        // Somebody who looks for a name needs the room, and can read this afterwards.
        val offer = (handsFree == HandsFree.State.OFF || handsFree == HandsFree.State.ALONE) && !field.isEditing && !(field.active && little)
        val beside = displayBar.visibility == View.VISIBLE && form != Form.TALL
        val inHead = !beside && little && form == Form.LINE && header.visibility == View.VISIBLE && field.visibility == View.VISIBLE && !field.active && look.dpOf(contentWide) >= 700
        val ofPerson = little && shown != null
        bluetoothPerson.shown(offer && ofPerson)
        bluetoothShort.shown(offer && beside)
        bluetoothWord.shown(offer && inHead)
        bluetooth.shown(offer && !beside && !inHead && !ofPerson)
    }

    private fun tap(row: Row) {
        when (row) {
            is Recent -> if (removing) host.delete(row.call.calls, row.call.title(data::readable)) else if (row.call.callable) host.call(row.call.number, row.call.person?.name.orEmpty())
            is Contact -> host.call(row.person)
            is Found -> row.match.number?.let { host.call(it.number, row.match.person.name) } ?: host.call(row.match.person)
            is Number -> host.call(row.number.number, row.person?.name.orEmpty())
            is Heading, is Past -> Unit
        }
    }

    private fun details(row: Row): Boolean {
        if (removing) return false
        shown = when (row) {
            is Recent -> if (row.call.callable) Shown(row.call.person, row.call.number) else return false
            is Contact -> Shown(row.person, "")
            is Found -> Shown(row.match.person, "")
            else -> return false
        }
        field.dismissInput()
        refresh(top = true)
        return true
    }

    // ---------------------------------------------------------------- what the lists hold

    private fun letterOf(person: Person) = PhoneText.letter(person.name)

    private fun rows(): List<Row> {
        val person = shown
        if (person != null) return details(person)
        if (field.active) {
            if (field.query.isBlank()) return contacts()
            val strangers = CallHistory.strangers(data.calls, data.book, field.query, MOST_OFTEN)
            return data.book.search(field.query, MOST_FOUND).map(::Found) +
                if (strangers.isEmpty()) emptyList() else listOf(Heading("Recent calls")) + strangers.map(::Recent)
        }
        return when (tab) {
            Tab.RECENTS -> CallHistory.rows(data.calls, data.book, show, data::day).map(::Recent)
            Tab.FAVORITES -> {
                val often = CallHistory.often(data.calls, data.book, MOST_OFTEN)
                data.book.favorites.map { Contact(it, "") } + if (often.isEmpty()) emptyList() else listOf(Heading("Often called")) + often.map { Contact(it, "") }
            }
            Tab.CONTACTS -> contacts()
            Tab.KEYPAD -> if (digits.isEmpty()) emptyList() else data.book.typed(digits, MOST_FOUND).map(::Found)
            Tab.VOICEMAIL -> emptyList()
        }
    }

    private fun contacts(): List<Row> {
        var last = ""
        return data.book.people.map { person ->
            val letter = letterOf(person)
            Contact(person, if (letter == last) "" else letter).also { last = letter }
        }
    }

    private fun details(of: Shown): List<Row> {
        val numbers = of.person?.numbers ?: listOf(PersonNumber(of.number, "Phone"))
        val calls = CallHistory.with(data.calls, numbers.map { it.number }, MOST_PAST)
        return numbers.map { Number(of.person, it) } + if (calls.isEmpty()) emptyList() else listOf(Heading("Calls")) + calls.map(::Past)
    }

    /** New lists, or another picture of the same one. */
    fun refresh(top: Boolean = false) {
        // What was open may have been deleted or renamed on the phone.
        shown?.person?.let { old -> if (data.loaded) shown = data.book.people.firstOrNull { it.id == old.id }?.let { Shown(it, shown?.number.orEmpty()) } ?: shown }
        rows = rows()
        positions.clear()
        rows.forEachIndexed { index, row -> if (row is Contact && row.letter.isNotEmpty()) positions.putIfAbsent(row.letter, index) }
        adapter.notifyDataSetChanged()
        if (top) list.setSelection(0)
        val person = shown
        val onRecents = tab == Tab.RECENTS
        if (removing && (rows.isEmpty() || !onRecents || field.active)) removing = false
        personTitle.text = person?.let { it.person?.name ?: data.readable(it.number) }.orEmpty()
        personHeader.shown(person != null)
        val onKeypad = tab == Tab.KEYPAD && !field.active && person == null
        header.shown(person == null && !onKeypad)
        val plain = !field.active
        title.text = if (onRecents && show.ordinal > CallHistory.Show.MISSED.ordinal) show.title else tab.title
        title.shown(plain && !(onRecents && form == Form.LINE && look.dpOf(contentWide) < 820))
        edit.shown(plain && onRecents && rows.isNotEmpty() && !field.active)
        edit.text = if (removing) "Done" else "Edit"
        edit.contentDescription = edit.text
        segments.shown(plain && onRecents)
        segments.show(when (show) { CallHistory.Show.ALL -> 0; CallHistory.Show.MISSED -> 1; else -> -1 })
        clearAll.shown(plain && onRecents && removing)
        filter.shown(plain && onRecents && !removing)
        val chosen = show.ordinal > CallHistory.Show.MISSED.ordinal
        filter.imageTintList = android.content.res.ColorStateList.valueOf(if (chosen) look.colors.accent() else look.colors.text())
        filter.contentDescription = "Choose which calls are shown. Now: ${show.title}"
        more.shown(plain && !onRecents)
        field.shown(tab != Tab.VOICEMAIL || field.active)
        header.requestLayout()
        tabs.show(tab)
        // The keyboard needs its place.
        tabs.shown(!field.isEditing)
        shade.shown(!field.isEditing && !onKeypad)
        val below = if (field.isEditing) look.dp(8) else covered
        val index = rows.size > LETTERS_FROM && positions.size > 3
        letters.shown(index)
        letters.show(positions.entries.sortedBy { it.value }.map { it.key })
        (letters.layoutParams as LayoutParams).bottomMargin = below
        list.setPadding(0, 0, if (index) look.dp(40) else 0, if (onKeypad) look.dp(8) else below)
        empty.setPadding(look.dp(20), look.dp(8), look.dp(20), if (onKeypad) look.dp(8) else below)
        showEmpty(rows.isEmpty())
        displayBar.shown(onKeypad)
        keypad.shown(onKeypad)
        val tall = form == Form.TALL
        panes.orientation = if (tall && onKeypad) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        (panes.layoutParams as LinearLayout.LayoutParams).bottomMargin = if (onKeypad) covered else 0
        beside.layoutParams = when {
            !onKeypad -> LinearLayout.LayoutParams(-1, -1)
            tall -> LinearLayout.LayoutParams(-1, 0, .42f)
            else -> LinearLayout.LayoutParams(0, -1, 1f)
        }
        keypad.layoutParams = if (tall) LinearLayout.LayoutParams(-1, 0, .58f).apply { topMargin = look.dp(8) }
            else LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = look.dp(18) }
        panes.requestLayout()
        lines(if (person != null) 10 else if (removing) 116 else if (tab == Tab.CONTACTS && !field.active || field.active && field.query.isBlank()) 98 else 72)
        offerBluetooth()
    }

    private fun showEmpty(isEmpty: Boolean) {
        empty.shown(isEmpty)
        list.shown(!isEmpty)
        if (!isEmpty) return
        val searching = field.active
        val onMailbox = tab == Tab.VOICEMAIL && !searching
        val needsPeople = (tab != Tab.RECENTS || searching) && !onMailbox
        val blocked = !onMailbox && if (needsPeople) !data.mayReadPeople else !data.mayReadCalls
        val number = if (onMailbox) data.mailbox() else ""
        allow.shown(blocked)
        mailbox.shown(number.isNotEmpty())
        val (title, text) = when {
            onMailbox -> if (number.isEmpty()) "No voicemail" to "Your SIM card has no number for it" else data.readable(number) to "The mailbox of your provider plays your messages"
            blocked && needsPeople -> "Contacts are not allowed yet" to "NewEra shows them here and nowhere else"
            blocked -> "Recent calls are not allowed yet" to "NewEra shows them here and nowhere else"
            !data.loaded -> "Reading…" to ""
            searching -> "Nobody found" to "Try another part of the name, or a number"
            tab == Tab.KEYPAD -> if (digits.isEmpty()) "" to "A number, or a name by the letters on the keys" else "" to "No contact with these digits"
            tab == Tab.FAVORITES -> "No Favorites" to "Mark contacts with the star on your phone. They appear here"
            tab == Tab.CONTACTS -> "No Contacts" to "None of your contacts has a phone number"
            show == CallHistory.Show.MISSED -> "No Missed Calls" to ""
            show != CallHistory.Show.ALL -> "No Calls" to ""
            else -> "No Recents" to ""
        }
        emptyTitle.text = title
        emptyTitle.shown(title.isNotEmpty())
        emptyText.text = text
        emptyText.shown(text.isNotEmpty())
    }

    // ---------------------------------------------------------------- rows

    private inner class Line : LinearLayout(activity) {
        val letter = look.text(16f, strong = true, color = look.colors.accent()).apply { gravity = Gravity.CENTER }
        val portrait = Portrait(activity, look)
        val title = look.text(20f, strong = true)
        val kind = look.picture(R.drawable.phone_incoming)
        val detail = look.text(16f, color = look.colors.textMuted()).apply { textDirection = View.TEXT_DIRECTION_LTR }
        val time = look.text(16f, color = look.colors.textMuted())
        val remove = look.picture(R.drawable.phone_remove, look.alarm)
        val info = look.picture(R.drawable.ic_info, look.colors.accent()).apply {
            val inset = look.dp(18)
            setPadding(inset, inset, inset, inset)
            background = Ui.pill(activity, look.colors)
            contentDescription = "Numbers and calls"
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            isClickable = true
            isFocusable = false // Otherwise the list would no longer take the tap on the row.
        }

        init {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            background = look.surface(0)
            addView(remove, LayoutParams(look.dp(30), look.dp(30)).apply { marginStart = look.dp(8); marginEnd = look.dp(6) })
            addView(letter, LayoutParams(look.dp(26), -2))
            addView(portrait, LayoutParams(look.dp(50), look.dp(50)).apply { marginStart = look.dp(8) })
            addView(look.column().apply {
                addView(title, LayoutParams(-1, -2))
                addView(look.row(kind, detail).apply {
                    (kind.layoutParams as LayoutParams).apply { width = look.dp(18); height = look.dp(18); marginEnd = look.dp(6) }
                    (detail.layoutParams as LayoutParams).apply { width = 0; weight = 1f }
                }, LayoutParams(-1, -2))
            }, LayoutParams(0, -2, 1f).apply { marginStart = look.dp(14); marginEnd = look.dp(6) })
            addView(time, LayoutParams(-2, -2).apply { marginEnd = look.dp(6) })
            addView(info, LayoutParams(look.dp(60), look.dp(60)))
            layoutParams = AbsListView.LayoutParams(-1, look.dp(InterfaceDesign.CAR_TARGET_DP))
        }

        fun show(name: String, second: String, person: Person?, icon: Int?, alarm: Boolean, more: Row?, mark: String?, at: String = "", bare: Boolean = false) {
            remove.shown(false)
            time.text = at
            time.shown(at.isNotEmpty())
            val end = look.dp(if (bare) 20 else 6)
            (time.layoutParams as LayoutParams).let { if (it.marginEnd != end) { it.marginEnd = end; time.layoutParams = it } }
            letter.shown(mark != null)
            letter.text = mark.orEmpty()
            title.text = name
            title.setTextColor(if (alarm) look.alarm else look.colors.text())
            detail.text = second
            (detail.parent as View).shown(second.isNotEmpty() || icon != null)
            kind.shown(icon != null)
            icon?.let { kind.setImageResource(it); kind.imageTintList = android.content.res.ColorStateList.valueOf(if (alarm) look.alarm else look.colors.textMuted()) }
            portrait.show(person?.name.orEmpty(), data.photo(person?.photo, ::picturesCame))
            // Without a number there is nothing to open. The times of all rows still stand below each other.
            info.visibility = if (more != null) View.VISIBLE else if (at.isNotEmpty() && !bare) View.INVISIBLE else View.GONE
            if (more == null) info.setOnClickListener(null) else info.setOnClickListener { details(more) }
            // The red of a missed call is not heard.
            val missed = if (alarm && name != MISSED && second != MISSED) MISSED else ""
            contentDescription = listOf(name, missed, second, at).filter { it.isNotEmpty() }.joinToString(", ")
        }
    }

    private var repaint = false
    /** Many pictures arrive one after the other. The list is painted once for them. */
    private fun picturesCame() {
        if (repaint) return
        repaint = true
        postDelayed({ repaint = false; adapter.notifyDataSetChanged() }, 120)
    }

    private inner class Rows : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (rows[position] is Heading) 1 else 0
        override fun areAllItemsEnabled() = false
        override fun isEnabled(position: Int) = rows[position].let { it !is Heading && it !is Past }

        override fun getView(position: Int, old: View?, parent: ViewGroup): View = when (val row = rows[position]) {
            is Heading -> (old as? TextView ?: look.text(16f, strong = true, color = look.colors.textMuted()).apply {
                gravity = Gravity.BOTTOM
                setPadding(look.dp(10), look.dp(14), 0, look.dp(8))
                layoutParams = AbsListView.LayoutParams(-1, -2)
            }).apply { text = row.text }
            else -> (old as? Line ?: Line()).apply { bind(this, row) }
        }
    }

    private fun bind(line: Line, row: Row) {
        when (row) {
            is Recent -> {
                val call = row.call
                val count = if (call.calls.size > 1) " (${call.calls.size})" else ""
                line.show(call.title(data::readable) + count, call.numberKind.ifEmpty { past(call.latest).substringBefore(',') },
                    call.person, icon(call.latest), call.latest.missed, row.takeIf { call.callable && !removing }, null, data.lately(call.latest.at), bare = removing)
                line.remove.shown(removing)
                if (removing) line.contentDescription = "Delete ${line.contentDescription}"
            }
            is Contact -> line.show(row.person.name, second(row.person), row.person, null, false, row, if (tab == Tab.CONTACTS || field.active) row.letter else null)
            is Found -> line.show(row.match.person.name, row.match.number?.let { "${it.kind}  ·  ${data.readable(it.number)}" } ?: second(row.match.person),
                row.match.person, null, false, row, null)
            is Number -> line.show(data.readable(row.number.number), row.number.kind, row.person, R.drawable.phone_answer, false, null, null)
            is Past -> line.show(past(row.call), data.ago(row.call.at), null, icon(row.call), row.call.missed, null, null)
            is Heading -> Unit
        }
        line.portrait.shown(row !is Number && row !is Past)
    }

    private fun second(person: Person) = person.numbers.singleOrNull()?.let { "${it.kind}  ·  ${data.readable(it.number)}" } ?: "${person.numbers.size} numbers"

    private fun past(call: PastCall): String {
        val kind = when (call.kind) {
            PastCall.Kind.INCOMING -> "Incoming"
            PastCall.Kind.OUTGOING -> if (call.seconds > 0) "Outgoing" else "No answer"
            PastCall.Kind.MISSED -> MISSED
            PastCall.Kind.DECLINED -> "Declined"
            PastCall.Kind.VOICEMAIL -> "Voicemail"
        }
        return if (call.seconds > 0) "$kind, ${PhoneText.duration(call.seconds)}" else kind
    }

    private fun icon(call: PastCall) = when (call.kind) {
        PastCall.Kind.OUTGOING -> R.drawable.phone_outgoing
        PastCall.Kind.MISSED, PastCall.Kind.DECLINED -> R.drawable.phone_missed
        else -> R.drawable.phone_incoming
    }

    private companion object {
        /** The height of a line in the head of the page. */
        const val BAR = 56
        const val MISSED = "Missed"
        const val MOST_WIDE = 1100
        const val MOST_DIGITS = 32
        const val MOST_FOUND = 40
        const val MOST_OFTEN = 8
        const val MOST_PAST = 20
        /** A short list needs no letters beside it. */
        const val LETTERS_FROM = 25
    }
}

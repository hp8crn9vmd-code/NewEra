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
import com.newera.launcher.ui.CatalogBar
import com.newera.launcher.ui.Ui
import com.newera.launcher.R as LauncherR

/**
 * Recent calls, favorites, contacts and the keypad. A wide screen shows a list and the keypad beside each other, and the
 * list follows the digits. A narrow one has the keypad on a page of its own.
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
    }

    enum class Tab(val title: String, val icon: Int) {
        RECENTS("Recents", R.drawable.ic_clock), FAVORITES("Favorites", R.drawable.phone_star),
        CONTACTS("Contacts", R.drawable.phone_people), KEYPAD("Keypad", R.drawable.phone_keypad)
    }

    private sealed interface Row
    private class Filter(val missed: Int) : Row
    private class Heading(val text: String) : Row
    private class Recent(val call: RecentCall) : Row
    private class Contact(val person: Person, val letter: String) : Row
    private class Found(val match: PhoneBook.Match) : Row
    private class Number(val person: Person?, val number: PersonNumber) : Row
    private class Past(val call: PastCall) : Row

    private var tab = Tab.RECENTS
    private var missedOnly = false
    /** Somebody whose numbers and calls are shown, or a number without a name. */
    private var shown: Shown? = null
    private data class Shown(val person: Person?, val number: String)
    private var digits = ""
    private var wide = false
    private var rows: List<Row> = emptyList()
    private val positions = HashMap<String, Int>()

    private val tabs = Tab.entries.map(::tabView)
    private val search = look.button(LauncherR.drawable.nl_search, "Search contacts", 17) { toggleSearch() }
    private val more = look.button(LauncherR.drawable.nl_more, "Phone options", 17) { host.options() }
    private val tabBar = look.row().apply { background = look.glass(); tabs.forEach { addView(it, LinearLayout.LayoutParams(0, -1, 1f)) } }
    private val header = look.row().apply {
        addView(tabBar, LinearLayout.LayoutParams(0, -1, 1f))
        addView(search, LinearLayout.LayoutParams(look.dp(60), -1).apply { marginStart = look.dp(6) })
        addView(more, LinearLayout.LayoutParams(look.dp(52), -1))
    }
    private val personTitle = look.text(22f, strong = true)
    private val personHeader = look.row().apply {
        addView(look.button(LauncherR.drawable.nl_back, "Back to the list", 17) { back() }, LinearLayout.LayoutParams(look.dp(60), -1))
        addView(personTitle, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = look.dp(8) })
    }
    private val field = CatalogBar(activity, look.colors, { requestFocus() }, { _ -> refresh(top = true) }).apply {
        setHint("Name or number")
        onSearchChanged { refresh(top = true); host.editingChanged() }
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
    private val list = ListView(activity).apply {
        divider = null
        clipToPadding = false
        selector = ringOnly()
        isDrawSelectorOnTop = true
        adapter = this@PhonePage.adapter
        contentDescription = "Calls and contacts"
        Ui.thinScrollBar(this, look.colors)
        setOnItemClickListener { _, _, position, _ -> rows.getOrNull(position)?.let(::tap) }
        setOnItemLongClickListener { _, _, position, _ -> rows.getOrNull(position)?.let(::details) ?: false }
    }
    private val emptyTitle = look.text(20f, strong = true).apply { maxLines = 2; gravity = Gravity.CENTER }
    private val emptyText = look.text(16f, color = look.colors.textMuted()).apply { maxLines = 4; gravity = Gravity.CENTER; setLineSpacing(0f, 1.15f) }
    private val allow = look.action(R.drawable.ic_shield, "Allow on the phone", look.colors.accent(), 18f) { host.allowOnPhone() }
    private val emptyIcon = ImageView(activity).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val empty = look.column().apply {
        gravity = Gravity.CENTER
        setPadding(look.dp(20), look.dp(8), look.dp(20), look.dp(8))
        addView(emptyIcon, LinearLayout.LayoutParams(look.dp(40), look.dp(40)).apply { bottomMargin = look.dp(10) })
        addView(emptyTitle, LinearLayout.LayoutParams(-1, -2))
        addView(emptyText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(6) })
        addView(allow, LinearLayout.LayoutParams(-2, look.dp(60)).apply { topMargin = look.dp(14) })
    }
    private val body = FrameLayout(activity).apply {
        addView(list, LayoutParams(-1, -1))
        addView(letters, LayoutParams(look.dp(40), -1, Gravity.RIGHT))
        addView(empty, LayoutParams(-1, -1))
        addView(letter, LayoutParams(look.dp(104), look.dp(104), Gravity.CENTER))
    }
    /** Calls are heard in the car over Bluetooth only. While that is missing, this is the first thing on the page. */
    private val bluetoothText = look.text(15.5f).apply { maxLines = 2; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val bluetoothWord = look.text(16f, strong = true, color = look.colors.accent()).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val bluetooth = look.row().apply {
        background = look.pressableGlass()
        foreground = look.ring()
        isFocusable = true
        setPadding(look.dp(16), 0, look.dp(18), 0)
        addView(look.picture(R.drawable.ic_bluetooth, look.colors.accent()), LinearLayout.LayoutParams(look.dp(24), look.dp(24)))
        addView(bluetoothText, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = look.dp(12); marginEnd = look.dp(10) })
        addView(bluetoothWord)
        Ui.asButton(this, null)
        setOnClickListener { host.turnOnBluetooth() }
        shown(false)
    }
    private val lists = look.column().apply {
        addView(header, LinearLayout.LayoutParams(-1, 0))
        addView(personHeader, LinearLayout.LayoutParams(-1, 0))
        addView(field, LinearLayout.LayoutParams(-1, -2))
        addView(bluetooth, LinearLayout.LayoutParams(-1, look.dp(60)).apply { topMargin = look.dp(8) })
        addView(body, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = look.dp(8) })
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
    private val guess = look.text(16f, color = look.colors.textMuted()).apply { gravity = Gravity.CENTER }
    private val keypad = KeypadView(activity, look, arabic(), { type(digits + it) }) { sign ->
        // Held, 0 is the plus of another country.
        (sign == '0' && digits.isEmpty()).also { if (it) type("+") }
    }.apply { call = look.action(R.drawable.phone_answer, "Call", PhoneLook.ANSWER) { dial() } }
    private val displayBar = look.row().apply {
        background = look.glass()
        addView(View(activity), LinearLayout.LayoutParams(look.dp(60), 1))
        addView(look.column().apply {
            gravity = Gravity.CENTER
            addView(typedText, LinearLayout.LayoutParams(-1, -2))
            addView(guess, LinearLayout.LayoutParams(-1, -2))
        }, LinearLayout.LayoutParams(0, -1, 1f))
        addView(erase, LinearLayout.LayoutParams(look.dp(60), -1))
    }
    private val dialer = look.column().apply {
        addView(displayBar, LinearLayout.LayoutParams(-1, 0))
        addView(keypad, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = look.dp(8) })
    }
    private val panes = look.row().apply {
        gravity = Gravity.TOP
        addView(lists, LinearLayout.LayoutParams(0, -1, 1.18f))
        addView(dialer, LinearLayout.LayoutParams(0, -1, 1f))
    }

    val editing get() = field.isEditing

    init {
        setBackgroundColor(look.colors.bg())
        isClickable = true // What lies below must not feel the finger.
        isFocusableInTouchMode = true
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        addView(panes, LayoutParams(-1, -1))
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

    private fun tabView(which: Tab): LinearLayout = look.row().apply {
        gravity = Gravity.CENTER
        background = look.surface(0)
        foreground = look.ring()
        isFocusable = true
        contentDescription = which.title
        addView(look.picture(which.icon), LinearLayout.LayoutParams(look.dp(22), look.dp(22)))
        addView(look.text(17f, strong = true).apply { text = which.title; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = look.dp(8) })
        Ui.asButton(this, null)
        setOnClickListener { open(which) }
    }

    private fun arrange() {
        val width = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val height = height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        wide = look.dpOf(width) >= WIDE_DP && width > height * 9 / 10
        val low = look.dpOf(height) < 380
        val edge = look.dp(if (low) 8 else 14)
        panes.setPadding(edge, edge, edge, edge)
        val bar = look.dp(if (low) 54 else 64)
        for (view in listOf(header, personHeader, displayBar)) view.layoutParams = (view.layoutParams as LinearLayout.LayoutParams).apply { this.height = bar }
        (dialer.layoutParams as LinearLayout.LayoutParams).marginStart = if (wide) look.dp(14) else 0
        if (wide && tab == Tab.KEYPAD) tab = Tab.RECENTS
        tabs[Tab.KEYPAD.ordinal].shown(!wide)
        // The words of the tabs, or only their symbols, as the room allows.
        val columns = if (wide) width * 118 / 218 else width - 2 * edge
        val each = look.dpOf(columns - 2 * edge) - 118
        val count = if (wide) 3 else 4
        for (view in tabs) {
            view.getChildAt(0).shown(each / count !in 84..127)
            view.getChildAt(1).shown(each / count >= 84)
        }
        list.setPadding(0, 0, 0, look.dp(8))
        refresh()
    }

    // ---------------------------------------------------------------- what the driver does

    fun open(which: Tab) {
        field.closeSearch()
        shown = null
        val again = tab == which
        tab = which
        refresh(top = true)
        if (again) list.smoothScrollToPosition(0)
    }

    /** Words of the driver, or a part of a name from the voice. */
    fun find(words: String) {
        shown = null
        if (tab == Tab.KEYPAD) tab = Tab.CONTACTS
        field.search(words)
        refresh(top = true)
    }

    fun enter(number: String) {
        field.closeSearch()
        shown = null
        if (!wide) tab = Tab.KEYPAD
        type(number)
    }

    private fun toggleSearch() {
        shown = null
        if (tab == Tab.KEYPAD) tab = Tab.CONTACTS
        field.toggleSearch()
    }

    fun dismissInput() = field.dismissInput()

    /** False when nothing is left to go back to. */
    fun back(): Boolean {
        when {
            shown != null -> { shown = null; refresh() }
            field.isSearching -> field.closeSearch()
            digits.isNotEmpty() -> type("")
            tab != Tab.RECENTS -> open(Tab.RECENTS)
            else -> return false
        }
        return true
    }

    /** Opened again, the page begins with the recent calls. */
    fun reset() {
        shown = null
        missedOnly = false
        field.closeSearch()
        tab = Tab.RECENTS
        type("")
        list.setSelection(0)
    }

    private fun type(next: String) {
        if (next.length > MOST_DIGITS) return
        val changed = digits != next
        digits = next
        val typed = next.isNotEmpty()
        typedText.text = if (typed) data.readable(next) else "Enter a number"
        typedText.setTextColor(if (typed) look.colors.text() else look.colors.textMuted())
        typedText.typeface = if (typed) Ui.font(activity, true) else Typeface.create(Ui.font(activity, false), Typeface.NORMAL)
        typedText.setTextSize(TypedValue.COMPLEX_UNIT_SP, when { !typed -> 19f; next.length > 14 -> 22f; else -> 29f })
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
        val state = HandsFree.status(activity).state
        val off = state == HandsFree.State.OFF
        bluetooth.shown(off || state == HandsFree.State.ALONE)
        bluetoothText.text = if (off) "Bluetooth is off. Calls stay on the phone" else "Your car is not connected for calls"
        bluetoothWord.text = if (off) "Turn on" else "Connect"
        bluetooth.contentDescription = "${bluetoothText.text}. ${bluetoothWord.text}"
    }

    private fun tap(row: Row) {
        when (row) {
            is Recent -> if (row.call.callable) host.call(row.call.number, row.call.person?.name.orEmpty())
            is Contact -> host.call(row.person)
            is Found -> row.match.number?.let { host.call(it.number, row.match.person.name) } ?: host.call(row.match.person)
            is Number -> host.call(row.number.number, row.person?.name.orEmpty())
            is Filter -> { missedOnly = !missedOnly; refresh(top = true) }
            is Heading, is Past -> Unit
        }
    }

    private fun details(row: Row): Boolean {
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
        if (field.isSearching) return if (field.query().isBlank()) contacts() else data.book.search(field.query(), MOST_FOUND).map(::Found)
        if (digits.isNotEmpty()) return data.book.typed(digits, MOST_FOUND).map(::Found)
        return when (tab) {
            Tab.RECENTS, Tab.KEYPAD -> {
                val missed = data.calls.count { it.missed }
                if (missed == 0) missedOnly = false
                val calls = CallHistory.rows(data.calls, data.book, missedOnly, data::day).map(::Recent)
                if (missed > 0) listOf(Filter(missed)) + calls else calls
            }
            Tab.FAVORITES -> {
                val often = CallHistory.often(data.calls, data.book, MOST_OFTEN)
                data.book.favorites.map { Contact(it, "") } + if (often.isEmpty()) emptyList() else listOf(Heading("Often called")) + often.map { Contact(it, "") }
            }
            Tab.CONTACTS -> contacts()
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
        personTitle.text = person?.let { it.person?.name ?: data.readable(it.number) }.orEmpty()
        personHeader.shown(person != null)
        header.shown(person == null && !field.isSearching)
        field.shown(person == null && field.isSearching || field.isEditing)
        val onKeypad = !wide && tab == Tab.KEYPAD && !field.isSearching && person == null
        for ((index, view) in tabs.withIndex()) paintTab(view, index == tab.ordinal && (digits.isEmpty() || !wide))
        val index = rows.size > LETTERS_FROM && positions.size > 3
        letters.shown(index)
        letters.show(positions.entries.sortedBy { it.value }.map { it.key })
        list.setPadding(0, 0, if (index) look.dp(40) else 0, look.dp(8))
        showEmpty(rows.isEmpty())
        // On a narrow screen the keypad page keeps the tabs above it.
        dialer.shown(wide || onKeypad)
        body.shown(!onKeypad)
        if (!wide) {
            (lists.layoutParams as LinearLayout.LayoutParams).apply { this.width = -1; weight = 0f; height = if (onKeypad) -2 else -1 }
            (dialer.layoutParams as LinearLayout.LayoutParams).apply { this.width = -1; weight = 1f; height = 0; topMargin = look.dp(8); marginStart = 0 }
        } else {
            (lists.layoutParams as LinearLayout.LayoutParams).apply { this.width = 0; weight = 1.18f; height = -1 }
            (dialer.layoutParams as LinearLayout.LayoutParams).apply { this.width = 0; weight = 1f; height = -1; topMargin = 0 }
        }
        panes.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        panes.requestLayout()
    }

    private fun paintTab(view: LinearLayout, on: Boolean) {
        view.background = look.surface(if (on) look.colors.surfaceHigh() else 0)
        view.isSelected = on
        val color = if (on) look.colors.text() else look.colors.textMuted()
        (view.getChildAt(0) as ImageView).imageTintList = android.content.res.ColorStateList.valueOf(if (on) look.colors.accent() else color)
        (view.getChildAt(1) as TextView).setTextColor(color)
    }

    private fun showEmpty(isEmpty: Boolean) {
        empty.shown(isEmpty)
        list.shown(!isEmpty)
        if (!isEmpty) return
        val searching = field.isSearching || digits.isNotEmpty()
        val needsPeople = tab != Tab.RECENTS || searching
        val blocked = if (needsPeople) !data.mayReadPeople else !data.mayReadCalls
        allow.shown(blocked)
        val (icon, title, text) = when {
            blocked && needsPeople -> Triple(R.drawable.phone_people, "Your contacts are not allowed yet", "NewEra shows them here and nowhere else")
            blocked -> Triple(R.drawable.ic_clock, "Your recent calls are not allowed yet", "NewEra shows them here and nowhere else")
            !data.loaded -> Triple(R.drawable.ic_clock, "Reading…", "")
            digits.isNotEmpty() && !field.isSearching -> Triple(R.drawable.phone_person, "No contact with these digits", "Tap Call to call the number")
            searching -> Triple(LauncherR.drawable.nl_search, "Nobody found", "Try another part of the name, or a number")
            tab == Tab.FAVORITES -> Triple(R.drawable.phone_star, "No favorites yet", "Mark contacts with the star on your phone. They appear here")
            tab == Tab.CONTACTS -> Triple(R.drawable.phone_people, "No contacts with a number", "")
            missedOnly -> Triple(R.drawable.phone_missed, "No missed calls", "")
            else -> Triple(R.drawable.ic_clock, "No calls yet", "")
        }
        emptyIcon.setImageResource(icon)
        emptyIcon.imageTintList = android.content.res.ColorStateList.valueOf(look.colors.textMuted())
        emptyTitle.text = title
        emptyText.text = text
        emptyText.shown(text.isNotEmpty())
        emptyIcon.shown(look.dpOf(body.height) >= 200 || body.height == 0)
    }

    // ---------------------------------------------------------------- rows

    private inner class Line : LinearLayout(activity) {
        val letter = look.text(16f, strong = true, color = look.colors.accent()).apply { gravity = Gravity.CENTER }
        val portrait = Portrait(activity, look)
        val title = look.text(20f, strong = true)
        val kind = look.picture(R.drawable.phone_incoming)
        val detail = look.text(15.5f, color = look.colors.textMuted()).apply { textDirection = View.TEXT_DIRECTION_LTR }
        val info = look.picture(R.drawable.ic_info, look.colors.textMuted()).apply {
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
            addView(letter, LayoutParams(look.dp(26), -2))
            addView(portrait, LayoutParams(look.dp(50), look.dp(50)).apply { marginStart = look.dp(8) })
            addView(look.column().apply {
                addView(title, LayoutParams(-1, -2))
                addView(look.row(kind, detail).apply {
                    (kind.layoutParams as LayoutParams).apply { width = look.dp(18); height = look.dp(18); marginEnd = look.dp(6) }
                    (detail.layoutParams as LayoutParams).apply { width = 0; weight = 1f }
                }, LayoutParams(-1, -2).apply { topMargin = look.dp(5) })
            }, LayoutParams(0, -2, 1f).apply { marginStart = look.dp(14); marginEnd = look.dp(6) })
            addView(info, LayoutParams(look.dp(60), look.dp(60)))
            layoutParams = AbsListView.LayoutParams(-1, look.dp(InterfaceDesign.CAR_TARGET_DP))
        }

        fun show(name: String, second: String, person: Person?, icon: Int?, alarm: Boolean, more: Row?, mark: String?) {
            letter.shown(mark != null)
            letter.text = mark.orEmpty()
            title.text = name
            title.setTextColor(if (alarm) PhoneLook.MISSED else look.colors.text())
            detail.text = second
            (detail.parent as View).shown(second.isNotEmpty() || icon != null)
            kind.shown(icon != null)
            icon?.let { kind.setImageResource(it); kind.imageTintList = android.content.res.ColorStateList.valueOf(if (alarm) PhoneLook.MISSED else look.colors.textMuted()) }
            portrait.show(person?.name.orEmpty(), data.photo(person?.photo, ::picturesCame))
            info.shown(more != null)
            if (more == null) info.setOnClickListener(null) else info.setOnClickListener { details(more) }
            contentDescription = listOf(name, second).filter { it.isNotEmpty() }.joinToString(", ")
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
        override fun getViewTypeCount() = 3
        override fun getItemViewType(position: Int) = when (rows[position]) { is Heading -> 1; is Filter -> 2; else -> 0 }
        override fun areAllItemsEnabled() = false
        override fun isEnabled(position: Int) = rows[position].let { it !is Heading && it !is Past }

        override fun getView(position: Int, old: View?, parent: ViewGroup): View = when (val row = rows[position]) {
            is Heading -> (old as? TextView ?: look.text(16f, strong = true, color = look.colors.textMuted()).apply {
                gravity = Gravity.BOTTOM
                setPadding(look.dp(10), look.dp(14), 0, look.dp(8))
                layoutParams = AbsListView.LayoutParams(-1, -2)
            }).apply { text = row.text }
            is Filter -> filter(old, row)
            else -> (old as? Line ?: Line()).apply { bind(this, row) }
        }

        private fun filter(old: View?, row: Filter): View {
            val view = old as? LinearLayout ?: look.row().apply {
                layoutParams = AbsListView.LayoutParams(-1, look.dp(58))
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                setPadding(0, 0, 0, look.dp(8))
                for (index in 0..1) addView(look.text(17f, strong = true).apply {
                    gravity = Gravity.CENTER
                    setPadding(look.dp(20), 0, look.dp(20), 0)
                    isClickable = true
                    isFocusable = false
                    setOnClickListener { missedOnly = index == 1; refresh(top = true) }
                }, LinearLayout.LayoutParams(-2, -1).apply { if (index > 0) marginStart = look.dp(8) })
            }
            for (index in 0..1) (view.getChildAt(index) as TextView).apply {
                val on = missedOnly == (index == 1)
                text = if (index == 0) "All" else "Missed (${row.missed})"
                background = if (on) look.surface(look.colors.surfaceHigh(), 25f) else look.pressableGlass(25f)
                setTextColor(if (on) look.colors.text() else look.colors.textMuted())
                isSelected = on
            }
            view.contentDescription = if (missedOnly) "Missed calls. Show all" else "All calls. Show the missed ones"
            return view
        }
    }

    private fun bind(line: Line, row: Row) {
        when (row) {
            is Recent -> {
                val call = row.call
                val count = if (call.calls.size > 1) " (${call.calls.size})" else ""
                line.show(call.title(data::readable) + count, listOf(call.numberKind, data.ago(call.latest.at)).filter { it.isNotEmpty() }.joinToString("  ·  "),
                    call.person, icon(call.latest), call.latest.missed, row.takeIf { call.callable }, null)
            }
            is Contact -> line.show(row.person.name, second(row.person), row.person, null, false, row, if (tab == Tab.CONTACTS || field.isSearching) row.letter else null)
            is Found -> line.show(row.match.person.name, row.match.number?.let { "${it.kind}  ·  ${data.readable(it.number)}" } ?: second(row.match.person),
                row.match.person, null, false, row, null)
            is Number -> line.show(data.readable(row.number.number), row.number.kind, row.person, R.drawable.phone_answer, false, null, null)
            is Past -> line.show(past(row.call), data.ago(row.call.at), null, icon(row.call), row.call.missed, null, null)
            is Heading, is Filter -> Unit
        }
        line.portrait.shown(row !is Number && row !is Past)
    }

    private fun second(person: Person) = person.numbers.singleOrNull()?.let { "${it.kind}  ·  ${data.readable(it.number)}" } ?: "${person.numbers.size} numbers"

    private fun past(call: PastCall): String {
        val kind = when (call.kind) {
            PastCall.Kind.INCOMING -> "Incoming"
            PastCall.Kind.OUTGOING -> if (call.seconds > 0) "Outgoing" else "No answer"
            PastCall.Kind.MISSED -> "Missed"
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
        const val WIDE_DP = 600
        const val MOST_DIGITS = 32
        const val MOST_FOUND = 40
        const val MOST_OFTEN = 8
        const val MOST_PAST = 20
        /** A short list needs no letters beside it. */
        const val LETTERS_FROM = 25
    }
}

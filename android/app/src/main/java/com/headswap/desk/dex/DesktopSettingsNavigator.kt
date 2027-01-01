package com.headswap.desk.dex

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.headswap.desk.R
import java.util.Locale

/** Settings are a short list of pages in named groups; each page builds its own cards. */
internal class DesktopSettingsNavigator(
    private val ui: DesktopSetupViews,
    header: LinearLayout,
    private val scroll: ScrollView,
    container: LinearLayout,
    private val exit: () -> Unit,
) {
    private class Page(val title: String, val body: LinearLayout, val row: DesktopSetupViews.Row, val terms: List<String>, val settings: List<String>) {
        var summary = ""
    }
    private class Section(val card: DesktopSetupViews.Card, val pages: MutableList<Page> = mutableListOf())
    private val pages = linkedMapOf<String, Page>()
    private val actions = mutableSetOf<String>()
    private val sections = mutableListOf<Section>()
    private val positions = mutableMapOf<String, Int>()
    private val history = mutableListOf<String?>()
    private val heading: TextView
    private val searchBar: FrameLayout
    private val search: EditText
    private val empty: TextView
    private val index: LinearLayout
    private val content: LinearLayout
    private var current: String? = null
    private var entry: String? = null
    private var revision = 0

    init {
        heading = ui.pageHeader(header, "Settings", back = ::back).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        header.isFocusableInTouchMode = true
        searchBar = FrameLayout(header.context).apply {
            header.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(4); bottomMargin = ui.dp(4) })
        }
        search = ui.field("Find a setting").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            filters = arrayOf(InputFilter.LengthFilter(80))
            minHeight = ui.dp(48)
            textSize = 16f
            // The glass before the words, and room for the button that clears them.
            setCompoundDrawablesRelativeWithIntrinsicBounds(context.getDrawable(R.drawable.ic_search)?.mutate()
                ?.apply { setTint(currentHintTextColor) }, null, null, null)
            compoundDrawablePadding = ui.dp(12)
            setPaddingRelative(ui.dp(14), ui.dp(8), ui.dp(48), ui.dp(8))
            setOnEditorActionListener { _, action, _ ->
                if (action != EditorInfo.IME_ACTION_SEARCH) false else {
                    dismissKeyboard()
                    true
                }
            }
        }
        searchBar.addView(search, FrameLayout.LayoutParams(-1, -2))
        val end = ui.column()
        searchBar.addView(end, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL))
        val clear = ui.iconButton(end, R.drawable.ic_close, "Clear search") { search.text.clear() }
            .apply {
                visibility = View.GONE
                imageTintList = ColorStateList.valueOf(search.currentHintTextColor) // As quiet as the glass.
                ui.dp(14).let { setPadding(it, it, it, it) }
            }
        index = ui.group(container)
        empty = ui.text(index, "No matching settings. Try a word like Wi-Fi or sound.").apply {
            setPadding(ui.dp(4), ui.dp(16), ui.dp(4), 0)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = View.GONE
        }
        content = ui.group(container)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(query: Editable?) {
                clear.visibility = if (query.isNullOrEmpty()) View.GONE else View.VISIBLE
                filter()
                if (current == null) {
                    ++revision
                    scroll.scrollTo(0, 0)
                }
            }
        })
    }

    /** Pages added next belong to this group. */
    fun section(title: String) {
        sections += Section(ui.card(index, title))
    }

    /** [settings]: the names of what stands on the page. A search names the ones it found. */
    fun subpage(id: String, title: String, summary: String, icon: Int, keywords: String, vararg settings: String): LinearLayout {
        check(id.isNotEmpty() && id !in pages)
        val section = sections.last()
        val row = ui.navigation(section.card.rows, title, summary, icon) { open(id) }
        val body = ui.group(content).apply { visibility = View.GONE }
        val page = Page(title, body, row, SettingsSearch.terms("$title $keywords ${settings.joinToString(" ")}"), settings.toList()).apply { this.summary = summary }
        pages[id] = page
        section.pages += page
        return body
    }

    /** A row of the list that does one thing instead of leading to a page. The search finds it too. */
    fun action(id: String, title: String, summary: String, icon: Int, keywords: String, action: () -> Unit): DesktopSetupViews.Row {
        check(id.isNotEmpty() && id !in pages && id !in actions)
        val section = sections.last()
        val row = ui.action(section.card.rows, title, summary, icon, action)
        actions += id
        section.pages += Page(title, content, row, SettingsSearch.terms("$title $keywords"), emptyList()).apply { this.summary = summary }
        return row
    }

    fun summary(id: String, text: String) {
        val page = pages[id] ?: return
        if (page.summary == text) return
        page.summary = text
        describe(page)
    }

    /** What the search found on the page, otherwise the state of the page. */
    private fun describe(page: Page) =
        page.row.summary(SettingsSearch.found(page.settings, search.text.toString()).joinToString(", ").ifEmpty { page.summary })

    fun reset() {
        search.text.clear()
        open(null)
    }

    private fun filter() {
        val query = search.text.toString()
        var any = false
        for (section in sections) {
            var shown = false
            for (page in section.pages) {
                val matches = SettingsSearch.matches(page.terms, query)
                page.row.visible(matches)
                describe(page)
                shown = shown || matches
            }
            section.card.visible(shown)
            any = any || shown
        }
        empty.visibility = if (any) View.GONE else View.VISIBLE
    }

    private fun dismissKeyboard() {
        if (!search.hasFocus()) return
        search.windowInsetsController?.hide(WindowInsets.Type.ime())
        (searchBar.parent as View).requestFocus()
    }

    fun open(id: String?) {
        require(id == null || id in pages)
        dismissKeyboard()
        positions[current.orEmpty()] = scroll.scrollY
        if (id == null) { history.clear(); entry = null }
        else if (id != current) history.add(current)
        current = id
        render()
    }
    /** A permission screen opened by the setup wizard returns to its caller with one Back. */
    fun openEntry(id: String) {
        open(id)
        history.clear()
        entry = id
    }
    fun back() {
        dismissKeyboard()
        // The first Back leaves the search, the next one the settings.
        if (current == null && search.text.isNotEmpty()) search.text.clear()
        else if (current == null || current == entry && history.isEmpty()) exit() else {
            positions[current.orEmpty()] = scroll.scrollY
            current = history.removeLastOrNull()
            render()
        }
    }
    private fun render() {
        val indexVisibility = if (current == null) View.VISIBLE else View.GONE
        index.visibility = indexVisibility
        searchBar.visibility = indexVisibility
        pages.forEach { (id, page) -> page.body.visibility = if (current == id) View.VISIBLE else View.GONE }
        heading.text = current?.let { pages.getValue(it).title } ?: "Settings"
        val target = ++revision
        val position = positions[current.orEmpty()] ?: 0
        scroll.post { if (target == revision) scroll.scrollTo(0, position) }
    }
    fun save(state: Bundle) {
        positions[current.orEmpty()] = scroll.scrollY
        state.putString("settings_query", search.text.toString())
        state.putString("settings_section", current)
        state.putString("settings_entry", entry)
        state.putStringArrayList("settings_history", ArrayList(history.map { it.orEmpty() }))
        state.putBundle("settings_scroll", Bundle().apply { positions.forEach { (key, value) -> putInt(key, value) } })
    }
    fun restore(state: Bundle?) {
        current = state?.getString("settings_section")?.takeIf { it in pages }
        entry = state?.getString("settings_entry")?.takeIf { it in pages }
        search.setText(state?.getString("settings_query").orEmpty())
        history.clear()
        state?.getStringArrayList("settings_history")?.filter { it.isEmpty() || it in pages }
            ?.forEach { history.add(it.takeIf(String::isNotEmpty)) }
        state?.getBundle("settings_scroll")?.let { saved -> saved.keySet().forEach { positions[it] = saved.getInt(it) } }
        render()
    }
}

/** Finds a page by the beginnings of words, as they are typed: "wi" is enough for Wi-Fi, and "ad" does not find "head unit". */
internal object SettingsSearch {
    private val between = Regex("""[^\p{L}\p{N}]+""")

    fun terms(text: String): List<String> = text.lowercase(Locale.ROOT).replace("-", "").split(between).filter(String::isNotEmpty)

    fun matches(terms: List<String>, query: String): Boolean {
        val words = terms(query)
        fun known(word: String) = terms.any { it.startsWith(word) }
        // "wi fi" and "blue tooth" are one word here.
        return words.all(::known) || words.size > 1 && known(words.joinToString(""))
    }

    /** The settings that [query] means by name: "res" finds "Resolution" and "Resume music". */
    fun found(settings: List<String>, query: String): List<String> =
        if (terms(query).isEmpty()) emptyList() else settings.filter { matches(terms(it), query) }
}

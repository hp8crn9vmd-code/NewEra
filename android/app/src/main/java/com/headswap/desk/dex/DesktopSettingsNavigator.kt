package com.headswap.desk.dex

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
    private data class Page(val title: String, val body: LinearLayout, val row: DesktopSetupViews.Row, val terms: String)
    private class Section(val card: DesktopSetupViews.Card, val pages: MutableList<Page> = mutableListOf())
    private val pages = linkedMapOf<String, Page>()
    private val sections = mutableListOf<Section>()
    private val positions = mutableMapOf<String, Int>()
    private val history = mutableListOf<String?>()
    private val heading: TextView
    private val searchBar: LinearLayout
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
        searchBar = LinearLayout(header.context).apply {
            gravity = Gravity.CENTER_VERTICAL
            header.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(4) })
        }
        search = ui.field("Find a setting").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            filters = arrayOf(InputFilter.LengthFilter(80))
            minHeight = ui.dp(48)
            textSize = 16f
            setOnEditorActionListener { _, action, _ ->
                if (action != EditorInfo.IME_ACTION_SEARCH) false else {
                    dismissKeyboard()
                    true
                }
            }
        }
        searchBar.addView(search, LinearLayout.LayoutParams(0, -2, 1f))
        val clear = ui.iconButton(searchBar, R.drawable.ic_close, "Clear search") { search.text.clear() }
            .apply { visibility = View.GONE }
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

    fun subpage(id: String, title: String, summary: String, icon: Int, keywords: String): LinearLayout {
        check(id.isNotEmpty() && id !in pages)
        val section = sections.last()
        val row = ui.navigation(section.card.rows, title, summary, icon) { open(id) }
        val body = ui.group(content).apply { visibility = View.GONE }
        val page = Page(title, body, row, normalized("$title $keywords"))
        pages[id] = page
        section.pages += page
        return body
    }

    fun summary(id: String, text: String) {
        pages[id]?.row?.summary(text)
    }

    fun reset() {
        search.text.clear()
        open(null)
    }

    private fun normalized(text: String) = text.lowercase(Locale.ROOT).replace("-", "")

    private fun filter() {
        val words = normalized(search.text.toString()).trim().split(WHITESPACE).filter(String::isNotEmpty)
        var any = false
        for (section in sections) {
            var shown = false
            for (page in section.pages) {
                val matches = words.all { it in page.terms }
                page.row.visible(matches)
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
        if (current == null || current == entry && history.isEmpty()) exit() else {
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

    private companion object {
        val WHITESPACE = Regex("""\s+""")
    }
}

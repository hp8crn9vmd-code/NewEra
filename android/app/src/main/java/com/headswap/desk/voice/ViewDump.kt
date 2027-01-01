package com.headswap.desk.voice

/**
 * Reads the list of views that every activity writes for `dumpsys activity`: class, place, state and the name that the
 * author gave to a view. It holds no text of the screen, and no hint or kind of input either.
 */
internal object ViewDump {
    /** What one activity shows, and where it stands on the display. An app can show two of them side by side. */
    class Page(val root: FieldFinder.Node, val left: Int, val top: Int)

    /** The pages of [task] that the driver uses. [complete]: false if the text broke off, and its last page with it. */
    fun pages(text: CharSequence, task: Int, complete: Boolean = true): List<Page> {
        val pages = ArrayList<Page>()
        var here = false
        // null: this activity has not said yet whether it is in front. Others of the same app may lie below it.
        var resumed: Boolean? = false
        var place = 0 to 0
        var base = -1
        val path = ArrayList<View?>()
        var root: View? = null
        // The last line may be cut in the middle, and would then seem to stand somewhere else.
        val whole = if (complete) text else text.subSequence(0, text.lastIndexOf('\n').coerceAtLeast(0))
        for (line in whole.lineSequence()) {
            val start = line.indexOfFirst { it != ' ' }
            if (base >= 0 && start <= base) {
                root?.let { pages += Page(it, place.first, place.second) }
                base = -1; root = null; resumed = false
                path.clear()
            }
            if (base >= 0) {
                val depth = (start - base) / 2 - 1
                if (depth < 0 || depth > path.size) continue
                while (path.size > depth) path.removeAt(path.lastIndex)
                val parent = path.lastOrNull()
                // Whatever hangs below a view that describes itself in its own way has no known place.
                val view = if (depth > 0 && parent == null) null else view(line.substring(start), depth == 0)
                if (depth == 0) root = view else if (view != null) parent?.children?.add(view)
                path.add(view)
                continue
            }
            val header = TASK.find(line)
            when {
                header != null -> here = header.groupValues[1].toIntOrNull() == task
                !here -> Unit
                line.startsWith("  ACTIVITY ") -> { resumed = null; place = 0 to 0 }
                resumed == null && line.startsWith("mResumed=", start.coerceAtLeast(0)) -> resumed = line.startsWith("mResumed=true", start)
                resumed == true && line.startsWith("mCurrentConfig=", start.coerceAtLeast(0)) -> BOUNDS.find(line)?.destructured?.let { (left, top) ->
                    place = (left.toIntOrNull() ?: 0) to (top.toIntOrNull() ?: 0) }
                resumed == true && line.endsWith("View Hierarchy:") -> base = start
            }
        }
        if (complete) root?.let { pages += Page(it, place.first, place.second) }
        return pages
    }

    /** The text fields and buttons of all pages in the pixels of the display. null if the text has no page, or broke off before it showed any of them. */
    fun fields(text: CharSequence, task: Int, complete: Boolean = true): List<ScreenField>? {
        val pages = pages(text, task, complete)
        if (pages.isEmpty()) return null
        return FieldFinder.merge(pages.mapNotNull { page ->
            val inside = (0 until page.root.childCount).mapNotNull(page.root::child)
            FieldFinder.find(page.root, maxOf(page.root.width, inside.maxOfOrNull { it.left + it.width } ?: 0),
                maxOf(page.root.height, inside.maxOfOrNull { it.top + it.height } ?: 0))?.map { it.moved(page.left, page.top) }
        }.ifEmpty { return null }).takeIf { complete || it.isNotEmpty() }
    }

    private fun view(line: String, decor: Boolean): View? {
        val match = VIEW.find(line)
        // Up to Android 13 the frame around the page gives only its name.
        if (match == null) return if (decor && line.startsWith("DecorView@")) View("DecorView", "VFE......", "........", 0, 0, 0, 0, null) else null
        val (name, state, more, left, top, right, bottom) = match.destructured
        fun number(text: String) = text.toIntOrNull() ?: 0
        return View(name, state, more, number(left), number(top), number(right), number(bottom), ID.find(line, match.range.last)?.groupValues?.get(1))
    }

    private class View(private val name: String, private val state: String, private val more: String,
        override val left: Int, override val top: Int, private val right: Int, private val bottom: Int, override val id: String?) : FieldFinder.Node {
        val children = ArrayList<View>()
        private val simple = name.substringAfterLast('.').substringAfterLast('$')

        override val visible get() = state[0] == 'V'
        override val width get() = right - left
        override val height get() = bottom - top
        override val className: String get() = if (editable) "android.widget.EditText" else name
        override val hint: CharSequence? get() = null
        override val description: CharSequence? get() = null
        override val text: CharSequence? get() = null
        override val inputType get() = 0
        override val clickable get() = state[6] == 'C'
        override val enabled get() = state[2] == 'E'
        override val focused get() = more[1] == 'F'
        override val childCount get() = if (scrolled) 0 else children.size
        override fun child(index: Int): FieldFinder.Node? = children.getOrNull(index)

        /** Authors name their own text fields as they like. A text field takes the focus, a tap and a long tap. */
        private val editable: Boolean get() = EDITABLE.containsMatchIn(simple) ||
            state[1] == 'F' && state[6] == 'C' && state[7] == 'L' && children.isEmpty() && id?.let(FIELD_ID::containsMatchIn) == true

        /** How far a page is scrolled is not in the text, so the places below are unknown as soon as it can scroll. */
        private val scrolled: Boolean get() = SCROLLS.containsMatchIn(simple) &&
            children.any { it.left < 0 || it.top < 0 || it.right > width || it.bottom > height }
    }

    private val BOUNDS = Regex("winConfig=\\{ ?mBounds=Rect\\((-?\\d+), (-?\\d+) - ")
    private val TASK = Regex("^TASK .* id=(\\d+) userId=")
    private val VIEW = Regex("^([\\w.$]+)\\{[0-9a-f]+ ([VIG.][F.][E.][D.][H.][V.][C.][L.][X.]) (\\S{8}) (-?\\d+),(-?\\d+)-(-?\\d+),(-?\\d+)")
    private val ID = Regex("[\\w.]+:id/(\\w+)")
    private val EDITABLE = Regex("EditText|AutoComplete|UrlBar|TextField|Entry$|EditView$")
    private val FIELD_ID = Regex("(?i)edit|input|entry|field|composer")
    private val SCROLLS = Regex("ScrollView|ViewPager")
}

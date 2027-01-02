package com.headswap.desk.voice

import com.headswap.desk.voice.FieldWords.Topic
import com.headswap.desk.voice.ScreenField.Kind

/**
 * Tells what the open app offers for spoken words: a search bar, a search button, a message box or another text field.
 * It looks at what each view says about itself, so it needs no list of apps.
 */
internal object FieldFinder {
    /** A view of the app, as Android describes it for assistants. [left] and [top] are relative to the parent. */
    interface Node {
        val visible: Boolean
        val left: Int
        val top: Int
        val width: Int
        val height: Int
        val scrollX: Int get() = 0
        val scrollY: Int get() = 0
        val className: String?
        val id: String?
        val hint: CharSequence?
        val description: CharSequence?
        val text: CharSequence?
        val inputType: Int
        val clickable: Boolean
        val enabled: Boolean
        val focused: Boolean
        val childCount: Int
        fun child(index: Int): Node?
    }

    private class Found(val field: ScreenField, val score: Int)
    private data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val size get() = (right - left).toLong() * (bottom - top)
    }
    private class Visit(val node: Node, val left: Int, val top: Int, val clip: Area, val tappable: Area?, val depth: Int)

    /** null if the screen is too large to read, so that nothing is decided on half of it. */
    fun find(root: Node, width: Int, height: Int): List<ScreenField>? {
        if (width <= 0 || height <= 0) return null
        val screen = Area(0, 0, width, height)
        val fields = ArrayList<ScreenField>()
        val buttons = ArrayList<Found>()
        val sends = ArrayList<Found>()
        val stack = ArrayDeque<Visit>()
        stack.addLast(Visit(root, root.left, root.top, screen, null, 0))
        var visited = 0
        while (stack.isNotEmpty()) {
            if (++visited > MAX_NODES) return null
            val here = stack.removeLast()
            val node = here.node
            if (!node.visible) continue
            val sized = node.width > 0 && node.height > 0
            val area = if (sized) cut(here.left, here.top, node.width, node.height, here.clip) else null
            // A page scrolled out of sight, or one that lies beside the screen.
            if (sized && area == null) continue
            val tappable = if (node.clickable && area != null && area.size * 100 <= screen.size * LARGEST_BUTTON_PERCENT) area else here.tappable
            if (area != null && node.enabled) {
                if (writable(node)) kind(node)?.let { fields += ScreenField(it, area.left, area.top, area.right, area.bottom, node.focused,
                    letters(node)) }
                else {
                    val target = tappable ?: area
                    val active = node.clickable || here.tappable != null
                    score(node, Topic.SEND, active).takeIf { it > 0 }?.let { sends += found(Kind.SEND, target, it) }
                    if (!barred(node)) score(node, Topic.SEARCH, active).takeIf { it > 0 }?.let { buttons += found(Kind.SEARCH_BUTTON, target, it) }
                }
            }
            if (here.depth >= MAX_DEPTH) continue
            for (i in node.childCount - 1 downTo 0) node.child(i)?.let {
                stack.addLast(Visit(it, here.left + it.left - node.scrollX, here.top + it.top - node.scrollY, area ?: here.clip, tappable, here.depth + 1))
            }
        }
        val send = sends.maxByOrNull { it.score }?.field
        // A box without a name beside a send button is a conversation.
        val single = fields.singleOrNull { it.kind == Kind.TEXT }
        val known = if (send != null && single != null && fields.none { it.kind == Kind.MESSAGE } &&
            kotlin.math.abs(single.centerY - send.centerY) <= maxOf(single.bottom - single.top, send.bottom - send.top))
            fields.map { if (it === single) it.copy(kind = Kind.MESSAGE) else it } else fields
        val talk = if (known.any { it.kind == Kind.MESSAGE }) known else known.map { if (it === lowest(known, screen)) it.copy(kind = Kind.MESSAGE) else it }
        // The clearest search button comes first, and of equal ones the highest on the screen.
        val search = buttons.sortedWith(compareByDescending<Found> { it.score }.thenBy { it.field.top }).map { it.field }.distinct().take(3)
        return (talk.sortedByDescending { it.focused }.take(ScreenField.MOST - 4) + search + listOfNotNull(send)).distinct()
    }

    /** What several windows of one app offer. Where the driver writes comes first, and a place for words before a button. */
    fun merge(pages: List<List<ScreenField>>): List<ScreenField> = pages.singleOrNull() ?: pages.flatten().distinct()
        .sortedBy { when { it.writable && it.focused -> 0; it.writable -> 1; it.kind == Kind.SEND -> 2; else -> 3 } }.take(ScreenField.MOST)

    /** One wide box without a name at the lower edge, and no other text field on the page: that is where people write to each other. */
    private fun lowest(fields: List<ScreenField>, screen: Area) = fields.singleOrNull()?.takeIf {
        it.kind == Kind.TEXT && it.centerY - screen.top > (screen.bottom - screen.top) * 3 / 4 && it.right - it.left >= (screen.right - screen.left) / 4
    }

    private fun found(kind: Kind, area: Area, score: Int) = Found(ScreenField(kind, area.left, area.top, area.right, area.bottom), score)

    private fun cut(left: Int, top: Int, width: Int, height: Int, clip: Area): Area? =
        Area(maxOf(left, clip.left), maxOf(top, clip.top), minOf(left + width, clip.right), minOf(top + height, clip.bottom))
            .takeIf { it.right - it.left >= SMALLEST && it.bottom - it.top >= SMALLEST }

    private fun writable(node: Node): Boolean {
        val name = node.className?.substringAfterLast('.') ?: return false
        return name.endsWith("EditText") || name.endsWith("AutoCompleteTextView") || name == "SearchAutoComplete"
    }

    private fun kind(node: Node): Kind? {
        val type = node.inputType and 0xf
        val variation = node.inputType and 0xff0
        // Android's own numbers of the password variations, for text and for digits.
        if (type == TEXT && variation in setOf(0x80, 0x90, 0xe0) || type == NUMBER && variation == 0x10) return null
        val labels = listOf(node.id, node.hint, node.description)
        fun says(topic: Topic) = labels.any { FieldWords.says(it, topic) }
        return when {
            says(Topic.PASSWORD) -> null
            type == NUMBER || type == PHONE || type == DATE -> Kind.NUMBER
            says(Topic.SEARCH) || type == TEXT && variation == 0x10 -> Kind.SEARCH // An address bar searches too.
            says(Topic.MESSAGE) || type == TEXT && variation in setOf(0x40, 0x50) -> Kind.MESSAGE
            else -> Kind.TEXT
        }
    }

    /** An empty field may give out its hint as its text. */
    private fun letters(node: Node): Int = node.text?.let { text -> if (text.isNotEmpty() && text.contentEquals(node.hint)) 0 else text.length } ?: -1

    private fun barred(node: Node) = listOf(node.id, node.description, node.text?.takeIf { it.length <= 40 })
        .any { FieldWords.says(it, Topic.NOT_A_SEARCH_BUTTON) }

    /** How surely this is the button. The name that the author gave to a view counts more than a text on the screen. */
    private fun score(node: Node, topic: Topic, active: Boolean): Int {
        if (!active) return 0
        val clickable = if (node.clickable) 1 else 0
        return when {
            FieldWords.startsWith(node.description, topic) -> 6 + clickable
            FieldWords.startsWith(node.hint, topic) -> 6 + clickable
            FieldWords.startsWith(node.text, topic) -> 4 + clickable
            node.id != null && node.childCount == 0 && FieldWords.says(node.id, topic) -> 2 + clickable
            else -> 0
        }
    }

    /** A long page in a browser. Looking at this many takes a small part of a second. */
    private const val MAX_NODES = 20_000
    private const val MAX_DEPTH = 120
    private const val SMALLEST = 8
    private const val LARGEST_BUTTON_PERCENT = 35
    private const val TEXT = 1
    private const val NUMBER = 2
    private const val PHONE = 3
    private const val DATE = 4
}

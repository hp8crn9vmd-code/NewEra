package com.headswap.desk.voice

import android.Manifest
import android.app.assist.AssistStructure
import android.os.Process
import android.view.View
import com.headswap.desk.BuildConfig
import com.headswap.desk.cluster.CarLifeForegroundGuidance
import com.headswap.desk.cluster.ShellActivityDump
import com.headswap.desk.cluster.ShellAssist
import com.headswap.desk.dex.ShellDisplayIme

/** Reads the text fields of the app in front on an owned HU display. Runs only when the driver speaks. */
internal object ShellFields {
    /** Longer than for navigation prompts: a browser needs a while to describe its page. */
    private const val ASSIST_MS = 1_800L
    /** The whole list of views is long, and an app with much to do writes it slowly. */
    private const val DUMP_MS = 3_500L
    private const val KEYBOARD_MS = 1_200L
    private const val PART_PERCENT = 90

    /** What the activated app process borrows for it. The Shizuku service has it already. */
    val permissions: List<String> get() = listOfNotNull(CarLifeForegroundGuidance.TASK_ASSIST_PERMISSION.takeIf { ShellAssist.available },
        Manifest.permission.DUMP, Manifest.permission.PACKAGE_USAGE_STATS)

    /** In the Shizuku service, which created the display itself. */
    fun read(displayId: Int, userId: Int): IntArray? =
        fields(displayId, userId, "com.android.shell") { ShellDisplayIme.requireOwned(displayId, Process.myUid()) }

    /** In the activated app process. */
    fun readDelegated(displayId: Int, userId: Int, requireOwnership: () -> Unit): IntArray? {
        if (Process.myUid() % 100000 < 10000) return null
        return fields(displayId, userId, BuildConfig.APPLICATION_ID, requireOwnership)
    }

    /**
     * Each way of asking has apps that it does not reach: a window that hides its content from assistants, a page that is
     * drawn and not built of views, an app that is busy. So the next one is asked as long as no place for words is known.
     */
    private fun fields(displayId: Int, userId: Int, caller: String, requireOwnership: () -> Unit): IntArray? {
        var seen: List<ScreenField>? = null
        fun enough() = seen.orEmpty().any { it.writable }
        // Two pages of one app can stand side by side. An assistant hears of one of them only.
        var beside = false
        if (ShellAssist.available) seen = ShellAssist.read(displayId, userId, caller, ASSIST_MS, { true }, requireOwnership) { structure, _ ->
            val covered = (0 until structure.windowNodeCount).map(structure::getWindowNodeAt).filter { it.displayId == displayId }.maxOfOrNull { it.width } ?: 0
            beside = covered > 0 && covered * 100 < ShellAssist.width(displayId, userId, requireOwnership) * PART_PERCENT
            fields(structure, displayId)
        }
        if (seen.isNullOrEmpty() || beside && seen.orEmpty().none { it.writable && (it.focused || it.kind == ScreenField.Kind.MESSAGE) }) ShellActivityDump.read(displayId, userId, DUMP_MS, requireOwnership) { text, complete, task ->
            ViewDump.fields(text, task, complete)
        }?.let { all -> seen = FieldFinder.merge(listOf(seen.orEmpty().filter { one -> all.none(one::samePlace) }, all).filter { it.isNotEmpty() }.ifEmpty { listOf(emptyList()) }) }
        if (!enough()) ShellAssist.front(displayId, userId, requireOwnership)?.let { front ->
            ShellActivityDump.keyboard(KEYBOARD_MS)?.let { EditorDump.field(it, displayId, front.pkg) }
        }?.let { seen = listOf(it) + seen.orEmpty() }
        return seen?.let { counted(it, displayId, userId, requireOwnership) }?.let(ScreenField::encode)
    }

    /** The list of views knows no text. What stands in the field is then counted by what it tells the keyboard. */
    private fun counted(all: List<ScreenField>, displayId: Int, userId: Int, requireOwnership: () -> Unit): List<ScreenField> {
        if (all.none(::uncounted)) return all
        val app = ShellAssist.front(displayId, userId, requireOwnership)?.pkg ?: return all
        val letters = ShellActivityDump.keyboard(KEYBOARD_MS)?.let { EditorDump.letters(it, displayId, app) } ?: return all
        return if (letters < 0) all else all.map { if (uncounted(it)) it.copy(length = letters) else it }
    }

    private fun uncounted(field: ScreenField) = field.writable && field.focused && !field.placeless && field.length < 0

    private fun fields(structure: AssistStructure, displayId: Int): List<ScreenField>? {
        val windows = (0 until structure.windowNodeCount).map(structure::getWindowNodeAt).filter { it.displayId == displayId }
        if (windows.isEmpty()) return null
        val width = windows.maxOf { it.left + it.width }
        val height = windows.maxOf { it.top + it.height }
        // A dialog comes after the page that it covers. The page counts only if the dialog takes no words.
        for (window in windows.asReversed()) {
            val found = FieldFinder.find(ViewNode(window.rootViewNode, window.left, window.top), width, height) ?: return null
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    private class ViewNode(private val node: AssistStructure.ViewNode, private val x: Int = 0, private val y: Int = 0) : FieldFinder.Node {
        override val visible get() = node.visibility == View.VISIBLE
        override val left get() = x + node.left
        override val top get() = y + node.top
        override val width get() = node.width
        override val height get() = node.height
        override val scrollX get() = node.scrollX
        override val scrollY get() = node.scrollY
        override val className get() = node.className
        override val id get() = node.idEntry
        override val hint get() = node.hint
        override val description get() = node.contentDescription
        override val text get() = node.text
        override val inputType get() = node.inputType
        override val clickable get() = node.isClickable
        override val enabled get() = node.isEnabled
        override val focused get() = node.isFocused
        override val childCount get() = node.childCount
        override fun child(index: Int) = node.getChildAt(index)?.let { ViewNode(it) }
    }
}

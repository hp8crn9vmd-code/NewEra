package com.headswap.desk.voice

import android.app.assist.AssistStructure
import android.os.Process
import android.view.View
import com.headswap.desk.BuildConfig
import com.headswap.desk.cluster.ShellAssist
import com.headswap.desk.dex.ShellDisplayIme

/** Reads the text fields of the app in front on an owned HU display. Runs only when the driver speaks. */
internal object ShellFields {
    /** Longer than for navigation prompts: a browser needs a while to describe its page. */
    private const val TIMEOUT_MS = 1_500L

    /** In the Shizuku service, which created the display itself. */
    fun read(displayId: Int, userId: Int): IntArray? = ShellAssist.read(displayId, userId, "com.android.shell", TIMEOUT_MS,
        { true }, { ShellDisplayIme.requireOwned(displayId, Process.myUid()) }) { structure, _ -> fields(structure, displayId) }

    /** In the activated app process. */
    fun readDelegated(displayId: Int, userId: Int, requireOwnership: () -> Unit): IntArray? {
        if (Process.myUid() % 100000 < 10000) return null
        return ShellAssist.read(displayId, userId, BuildConfig.APPLICATION_ID, TIMEOUT_MS, { true }, requireOwnership) { structure, _ ->
            fields(structure, displayId)
        }
    }

    private fun fields(structure: AssistStructure, displayId: Int): IntArray? {
        val windows = (0 until structure.windowNodeCount).map(structure::getWindowNodeAt).filter { it.displayId == displayId }
        if (windows.isEmpty()) return null
        val width = windows.maxOf { it.left + it.width }
        val height = windows.maxOf { it.top + it.height }
        // A dialog comes after the page that it covers. The page counts only if the dialog takes no words.
        for (window in windows.asReversed()) {
            val found = FieldFinder.find(ViewNode(window.rootViewNode, window.left, window.top), width, height) ?: return null
            if (found.isNotEmpty()) return ScreenField.encode(found)
        }
        return IntArray(0)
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

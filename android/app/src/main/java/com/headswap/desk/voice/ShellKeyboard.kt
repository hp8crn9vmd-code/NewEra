package com.headswap.desk.voice

import com.headswap.desk.cluster.ShellActivityDump
import com.headswap.desk.cluster.ShellAssist
import com.headswap.desk.dex.ShellDisplayIme

/** What the keyboard does on an owned HU display. Asked a few times after a tap, so it asks the app itself nothing. */
internal object ShellKeyboard {
    private const val DUMP_MS = 900L

    /** [cover]: see [ShellDisplayIme.cover], null if unknown. Kinds only, never what is written. */
    fun read(displayId: Int, userId: Int, cover: Int?, requireOwnership: () -> Unit): IntArray? {
        if (cover == null) return null
        if (cover <= 0) return CarKeyboard(false).encode()
        val field = ShellAssist.front(displayId, userId, requireOwnership)?.pkg?.let { app ->
            ShellActivityDump.keyboard(DUMP_MS)?.let { EditorDump.field(it, displayId, app) }
        }
        return CarKeyboard(true, cover - 1, field).encode()
    }
}

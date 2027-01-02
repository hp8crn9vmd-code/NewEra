package com.headswap.desk.voice

/** One place on the screen of the open app that spoken words can go to. In pixels of the app's own display. */
internal data class ScreenField(val kind: Kind, val left: Int, val top: Int, val right: Int, val bottom: Int, val focused: Boolean = false,
    /** How many letters a text field holds. A number and not the letters, to see that the words have arrived. -1 if unknown. */
    val length: Int = -1) {
    enum class Kind {
        /** A search bar that takes text. */
        SEARCH,
        /** Opens the search: a magnifier, or a bar that only looks like a text field. */
        SEARCH_BUTTON,
        /** The box of a conversation, a comment or a reply. */
        MESSAGE,
        /** Sends what stands in the message box. */
        SEND,
        /** Any other text field, such as a note or a form. Password fields are never reported. */
        TEXT,
        /** Takes digits only: a telephone number, an amount, a date. */
        NUMBER
    }

    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
    /** Known from the keyboard alone: it has the focus already, and nobody knows where it stands. */
    val placeless get() = left == 0 && top == 0 && right == 1 && bottom == 1
    val writable get() = kind == Kind.SEARCH || kind == Kind.MESSAGE || kind == Kind.TEXT || kind == Kind.NUMBER

    fun moved(x: Int, y: Int) = if (x == 0 && y == 0) this else copy(left = left + x, top = top + y, right = right + x, bottom = bottom + y)

    fun samePlace(other: ScreenField) = kind == other.kind && kotlin.math.abs(centerX - other.centerX) < 24 &&
        kotlin.math.abs(centerY - other.centerY) < 24

    companion object {
        private const val SIZE = 7
        const val MOST = 12

        /** Kinds, places and a length only. No text of the app ever leaves the process that read the screen. */
        fun encode(fields: List<ScreenField>): IntArray = fields.take(MOST).flatMap {
            listOf(it.kind.ordinal, it.left, it.top, it.right, it.bottom, if (it.focused) 1 else 0, it.length)
        }.toIntArray()

        /** null if the screen is unknown. */
        fun decode(values: IntArray?): List<ScreenField>? {
            if (values == null || values.size % SIZE != 0 || values.size > MOST * SIZE) return null
            return values.toList().chunked(SIZE).map { v ->
                val kind = Kind.entries.getOrNull(v[0]) ?: return null
                if (v[1] < 0 || v[2] < 0 || v[3] <= v[1] || v[4] <= v[2] || v[5] !in 0..1 || v[6] < -1) return null
                ScreenField(kind, v[1], v[2], v[3], v[4], v[5] == 1, v[6])
            }
        }
    }
}

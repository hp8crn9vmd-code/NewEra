package com.headswap.desk.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.LinearLayout

/**
 * A card on a low screen, or with large letters. What does not fit would be cut off at its lower edge, and there stand the
 * buttons and the words that are going to be sent. So the texts give up lines instead, the first of [texts] first.
 */
@SuppressLint("ViewConstructor")
internal class GivingColumn(context: Context) : LinearLayout(context) {
    /** [most]: the lines it has where there is room. One line always stays. */
    class Text(val most: Int, val set: (Int) -> Unit)

    val texts = ArrayList<Text>()

    init {
        orientation = VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        if (MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED) return super.onMeasure(widthSpec, heightSpec)
        val room = MeasureSpec.getSize(heightSpec)
        val all = texts.map(Text::most)
        for (given in 0..spare(all)) {
            left(all, given).forEachIndexed { i, lines -> texts[i].set(lines) }
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (measuredHeight <= room) return
        }
        super.onMeasure(widthSpec, heightSpec)
    }

    companion object {
        fun spare(most: List<Int>) = most.sumOf { maxOf(0, it - 1) }

        /** How many lines each text still has after [given] lines were given up. */
        fun left(most: List<Int>, given: Int): List<Int> {
            var still = given
            return most.map { lines -> minOf(still, maxOf(0, lines - 1)).let { still -= it; lines - it } }
        }
    }
}

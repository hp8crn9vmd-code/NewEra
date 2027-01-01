package com.headswap.desk.desktop

/** The size of NewEra's bar on the car screen, for its buttons and symbols alike. The apps get or give the room. */
enum class BarSize(val title: String, val percent: Int) {
    SMALL("Small", 80),
    SMALLER("Smaller", 90),
    NORMAL("Normal", 100),
    LARGER("Larger", 115),
    LARGEST("Largest", 130);

    companion object {
        fun of(percent: Int): BarSize = entries.firstOrNull { it.percent == percent } ?: NORMAL
    }
}

package com.headswap.desk.ui

import android.view.Window

/** Draws behind the system bars. Android 15 and newer always do; Android 13 and 14 have to be told. */
@Suppress("DEPRECATION")
internal fun Window.drawBehindBars() = setDecorFitsSystemWindows(false)

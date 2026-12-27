package com.headswap.desk

import android.os.Process

/**
 * Threads that carry the picture to the car and the touch back get the rank Android gives to its own drawing, so that
 * work in the background does not hold them up on a busy phone. As in HeadSwap (commit d6e59fe6). Call it on the thread itself.
 */
internal fun rankLikeTheScreen() { runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY) } }

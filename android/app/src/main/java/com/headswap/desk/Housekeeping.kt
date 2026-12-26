package com.headswap.desk

import android.content.Context
import com.headswap.desk.update.SelfUpdate
import java.io.File

/** What earlier runs of the app left behind: why they ended, and storage nobody needs. Once per start, in the background. */
internal object Housekeeping {
    fun start(app: Context, logs: File, currentLog: File?) {
        val startedAt = System.currentTimeMillis()
        Thread({
            try {
                CrashLog.reportPastExits(app)
            } catch (e: Exception) {
                AppLog.e("CRASH the reasons of past exits could not be read", e)
            }
            try {
                val old = LogFiles.prune(logs, currentLog)
                val updates = SelfUpdate.cleanUp(app, startedAt)
                if (old + updates > 0) AppLog.i("storage: deleted $old old logs, $updates files of finished updates", ui = false)
            } catch (e: Exception) {
                AppLog.e("storage: cleaning up", e)
            }
        }, "newera-cleanup").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }
}

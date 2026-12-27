package com.headswap.desk.diag

import android.app.ApplicationExitInfo
import android.content.Context

/** The last connections, kept on the phone for the check of the help page. */
internal class ConnectionLog(context: Context) {
    private val store = context.applicationContext.getSharedPreferences("connection_log", Context.MODE_PRIVATE)

    /** Survives the end of the process: how the next start knows that a connection was running. */
    fun begin(now: Long = System.currentTimeMillis()) { store.edit().putLong(OPEN, now).apply() }

    fun end(record: ConnectionRecord?) {
        val edit = store.edit().remove(OPEN)
        if (record != null) edit.putString(LIST, append(record))
        edit.apply()
    }

    val openSince: Long get() = store.getLong(OPEN, 0)

    /** The process that held the connection opened at [since] ended at [at] for [reason]. */
    fun died(since: Long, at: Long, reason: Int) {
        val death = death(reason)
        val edit = store.edit()
        if (openSince == since) edit.remove(OPEN)
        if (death != ConnectionRecord.Death.NO)
            edit.putString(LIST, append(ConnectionRecord(at, ((at - since) / 1000).coerceAtLeast(0).toInt(), died = death)))
        edit.apply()
    }

    fun diagnose(now: Long = System.currentTimeMillis()): ConnectionDiagnosis.Result? = ConnectionDiagnosis.check(read(), now)
    fun clear() { store.edit().remove(LIST).apply() }

    private fun read() = store.getString(LIST, "").orEmpty().lines().mapNotNull(ConnectionRecord::read)
    private fun append(record: ConnectionRecord) = (read() + record).takeLast(KEEP).joinToString("\n") { it.write() }

    companion object {
        private const val OPEN = "open"
        private const val LIST = "list"
        private const val KEEP = 30

        /** An update of the app, a forced stop and a normal exit are no faults. */
        fun death(reason: Int): ConnectionRecord.Death = when (reason) {
            ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_SIGNALED,
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> ConnectionRecord.Death.ANDROID
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_ANR -> ConnectionRecord.Death.FAULT
            else -> ConnectionRecord.Death.NO
        }
    }
}

package com.headswap.desk.reserve

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.util.AtomicFile
import org.json.JSONObject
import org.json.JSONArray
import java.io.File

/** Local encrypted production ledger; does not provide server-side verification. */
internal class LocalReserveStore(context: Context) {
    private val app = context.applicationContext
    private val file = AtomicFile(File(app.noBackupFilesDir, "reserve-local-v1.enc"))

    private data class State(val boot: Int, val elapsed: Long, val wall: Long,
                             val millis: Long, val seen: Set<String>)

    private fun boot() = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, -1)
    private fun load(): State? {
        val encoded = try { file.readFully() } catch (e: java.io.FileNotFoundException) {
            if (file.baseFile.exists()) throw e
            return null
        }
        val j = JSONObject(String(ReserveCipher.open(String(encoded, Charsets.UTF_8)), Charsets.UTF_8))
        require(j.getInt("v") == 1)
        val ids = j.getJSONArray("seen")
        require(ids.length() <= 10000)
        val s = State(j.getInt("boot"), j.getLong("elapsed"), j.getLong("wall"),
            j.getLong("millis"), (0 until ids.length()).map { ids.getString(it) }.toSet())
        require(s.boot >= 0 && s.elapsed >= 0 && s.wall >= 0 && s.millis in 0..216000000L)
        return s
    }

    private fun remaining(s: State?, boot: Int, elapsed: Long, wall: Long): Long {
        if (s == null) return 0
        return LocalReserveClock.remaining(s.millis, s.boot, s.elapsed, s.wall, boot, elapsed, wall)
    }

    fun remainingSeconds(): Long = synchronized(lock) {
        runCatching { remaining(load(), boot(), SystemClock.elapsedRealtime(), System.currentTimeMillis()) / 1000 }
            .getOrDefault(0)
    }

    /** Exact millisecond capacity check and timer from a single synchronized read. */
    fun snapshot(): ReserveSnapshot = synchronized(lock) {
        runCatching {
            val boot = boot()
            require(boot >= 0)
            val state = load()
            ReserveSnapshot(remaining(state, boot, SystemClock.elapsedRealtime(), System.currentTimeMillis()),
                true, state?.seen.orEmpty().size < 10000)
        }.getOrDefault(ReserveSnapshot(0, false, false))
    }

    fun canRecharge(): Boolean = snapshot().canRecharge

    /** Only call after SDK onVideoCompleted; caller must bind ID to one ad show. */
    fun recordEarnedReward(id: String): Boolean = synchronized(lock) {
        runCatching {
            require(id.matches(Regex("[A-Za-z0-9_-]{16,128}")))
            val boot = boot()
            val elapsed = SystemClock.elapsedRealtime()
            val wall = System.currentTimeMillis()
            require(boot >= 0 && wall >= 0)
            val old = load()
            val seen = old?.seen.orEmpty()
            if (id in seen || seen.size >= 10000) return@runCatching false
            val balance = remaining(old, boot, elapsed, wall)
            if (balance > 172800000L) return@runCatching false
            val j = JSONObject().put("v", 1).put("boot", boot).put("elapsed", elapsed)
                .put("wall", wall).put("millis", balance + 43200000L)
                .put("seen", JSONArray((seen + id).toList()))
            val bytes = ReserveCipher.seal(j.toString().toByteArray(Charsets.UTF_8)).toByteArray(Charsets.UTF_8)
            val out = file.startWrite()
            try {
                out.write(bytes)
                file.finishWrite(out)
            } catch (e: Exception) {
                file.failWrite(out)
                throw e
            }
            true
        }.getOrDefault(false)
    }

    private companion object { val lock = Any() }
}

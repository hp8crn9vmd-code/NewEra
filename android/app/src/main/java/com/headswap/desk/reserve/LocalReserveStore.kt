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

    /** When the last no-ad grant was given; absent in older ledgers. */
    private data class Free(val boot: Int, val elapsed: Long, val wall: Long)
    private data class State(val boot: Int, val elapsed: Long, val wall: Long,
                             val millis: Long, val seen: Set<String>, val free: Free?)

    private fun boot() = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, -1)
    private fun load(): State? {
        val encoded = try { file.readFully() } catch (e: java.io.FileNotFoundException) {
            if (file.baseFile.exists()) throw e
            return null
        }
        val plain = try { ReserveCipher.open(String(encoded, Charsets.UTF_8)) } catch (e: Exception) {
            if (!ReserveCipher.lostForGood(e)) throw e
            // Start over, as after clearing the app's data; otherwise recharging stays blocked forever.
            android.util.Log.w("DriveReserve", "Saved reserve cannot be opened (${e.javaClass.simpleName}); starting a new one")
            return null
        }
        val j = JSONObject(String(plain, Charsets.UTF_8))
        require(j.getInt("v") == 1)
        val ids = j.getJSONArray("seen")
        require(ids.length() <= 10000)
        val s = State(j.getInt("boot"), j.getLong("elapsed"), j.getLong("wall"),
            j.getLong("millis"), (0 until ids.length()).map { ids.getString(it) }.toSet(),
            j.optJSONObject("free")?.let { Free(it.getInt("boot"), it.getLong("elapsed"), it.getLong("wall")) })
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
    fun recordEarnedReward(id: String): Boolean = grant(id, free = false)

    /**
     * Only call when both ad networks answered that they have no video. At most once per 24 hours;
     * the same amount, capacity and duplicate rules as an earned reward.
     */
    fun recordFreeGrant(id: String): Boolean = grant(id, free = true)

    /** Milliseconds until the next no-ad grant, or null when the ledger cannot be read. */
    fun freeWaitMillis(): Long? = synchronized(lock) {
        runCatching {
            val boot = boot()
            require(boot >= 0)
            freeWait(load()?.free, boot, SystemClock.elapsedRealtime(), System.currentTimeMillis())
        }.getOrNull()
    }

    private fun freeWait(last: Free?, boot: Int, elapsed: Long, wall: Long) =
        if (last == null) 0L
        else LocalReserveClock.freeWait(last.boot, last.elapsed, last.wall, boot, elapsed, wall)

    private fun grant(id: String, free: Boolean): Boolean = synchronized(lock) {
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
            if (free && freeWait(old?.free, boot, elapsed, wall) > 0) return@runCatching false
            val lastFree = if (free) Free(boot, elapsed, wall) else old?.free
            val j = JSONObject().put("v", 1).put("boot", boot).put("elapsed", elapsed)
                .put("wall", wall).put("millis", balance + 43200000L)
                .put("seen", JSONArray((seen + id).toList()))
            if (lastFree != null) j.put("free", JSONObject().put("boot", lastFree.boot)
                .put("elapsed", lastFree.elapsed).put("wall", lastFree.wall))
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

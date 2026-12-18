package newera.desk

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

/** The connection state shown on the phone, updated by [ProjectionService]. */
object Status {
    enum class State { IDLE, WAITING, CONNECTING, PROJECTING, PAUSED, ERROR }
    data class Snapshot(val state: State, val detail: String = "")

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(Snapshot) -> Unit>()
    @Volatile var current = Snapshot(State.IDLE)
        private set

    fun set(state: State, detail: String = "") {
        val snapshot = Snapshot(state, detail)
        current = snapshot
        main.post { listeners.forEach { it(snapshot) } }
    }

    fun observe(listener: (Snapshot) -> Unit): () -> Unit {
        listeners += listener
        listener(current)
        return { listeners -= listener }
    }
}

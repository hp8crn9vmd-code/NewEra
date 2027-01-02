// SPDX-License-Identifier: GPL-3.0-or-later
package carlinkpro.wireless

import carlinkpro.End
import carlinkpro.RouteFailure
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Hands Android's callbacks to the one thread that waits for them. */
internal class Signals<T : Any> {
    private val queue = LinkedBlockingQueue<Any>()
    @Volatile private var closed = false

    fun send(value: T) { queue.offer(value) }

    /** The next signal, or null after [millis]. Throws when the connection was ended meanwhile. */
    @Suppress("UNCHECKED_CAST")
    fun await(millis: Long): T? {
        if (closed) throw cancelled()
        val value = queue.poll(millis.coerceAtLeast(0), TimeUnit.MILLISECONDS)
        if (closed || value === END) throw cancelled()
        return value as T?
    }

    fun clear() = queue.clear()
    fun close() { closed = true; queue.offer(END) }

    private fun cancelled() = RouteFailure(End.CANCELLED, "ended")
    private companion object { val END = Any() }
}

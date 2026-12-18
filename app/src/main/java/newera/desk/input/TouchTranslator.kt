package newera.desk.input

/** One pointer of a synthesized event, in display pixels. */
data class Pointer(val id: Int, val x: Float, val y: Float)

/**
 * One event to inject. [action] is a full Android MotionEvent action: the masked action, with the pointer index in
 * bits 8..15 for POINTER_DOWN and POINTER_UP. [downTime] is the uptime of the gesture's first DOWN.
 */
data class PointerFrame(val action: Int, val downTime: Long, val eventTime: Long, val pointers: List<Pointer>)

/**
 * Turns head-unit touches (already mapped to display pixels) into a well-formed Android pointer stream:
 * every gesture starts with DOWN and ends with UP or CANCEL, pointer indexes match the pointer list, and a second
 * finger is added and removed with POINTER_DOWN and POINTER_UP. Head units in gesture mode report a tap as a single
 * "click" message; it becomes DOWN and UP unless a raw gesture just delivered the same tap.
 *
 * Plain Kotlin with an injectable clock so it can be unit tested without a device.
 */
class TouchTranslator(private val clock: () -> Long) {
    private val active = LinkedHashMap<Int, Pointer>()
    private var downTime = 0L
    private var lastUp = Long.MIN_VALUE / 2

    /** [action] uses CarLife's MotionEvent-style codes; [points] carry ids 0 and 1. */
    fun translate(action: Int, points: List<Pointer>, gesture: Boolean): List<PointerFrame> {
        if (points.isEmpty()) return emptyList()
        val now = clock()
        return when (action and 0xFF) {
            DOWN -> {
                val out = mutableListOf<PointerFrame>()
                if (active.isNotEmpty()) out += cancel(now)
                downTime = now
                active[points[0].id] = points[0]
                out += frame(DOWN, now)
                // A raw DOWN can already carry the second finger.
                points.drop(1).forEach { out += addPointer(it, now) }
                out
            }
            MOVE -> {
                if (active.isEmpty()) return emptyList()
                points.forEach { if (it.id in active) active[it.id] = it }
                listOf(frame(MOVE, now))
            }
            POINTER_DOWN -> {
                if (active.isEmpty()) return emptyList()
                val added = points.firstOrNull { it.id !in active } ?: return emptyList()
                points.forEach { if (it.id in active) active[it.id] = it }
                listOf(addPointer(added, now))
            }
            POINTER_UP -> {
                if (active.size < 2) return emptyList()
                val leaving = ((action shr 8) and 0xFF).coerceIn(0, active.size - 1)
                points.forEach { if (it.id in active) active[it.id] = it }
                val out = frame(POINTER_UP or (leaving shl 8), now)
                active.remove(active.keys.elementAt(leaving))
                listOf(out)
            }
            UP -> {
                if (active.isEmpty()) return emptyList()
                val out = mutableListOf<PointerFrame>()
                // Lift any extra finger first so UP carries exactly one pointer.
                while (active.size > 1) {
                    out += frame(POINTER_UP or ((active.size - 1) shl 8), now)
                    active.remove(active.keys.last())
                }
                val id = active.keys.first()
                points.firstOrNull { it.id == id }?.let { active[id] = it }
                out += frame(UP, now)
                active.clear()
                lastUp = now
                out
            }
            CANCEL_OR_CLICK -> when {
                !gesture -> if (active.isEmpty()) emptyList() else listOf(cancel(now))
                active.isNotEmpty() || now - lastUp < TAP_DEDUP_MS -> emptyList()
                else -> {
                    val p = points[0].copy(id = 0)
                    lastUp = now
                    listOf(
                        PointerFrame(DOWN, now, now, listOf(p)),
                        PointerFrame(UP, now, now + TAP_MS, listOf(p)),
                    )
                }
            }
            else -> emptyList()
        }
    }

    /** Ends any gesture in progress, for example when the video stops with a finger still down. */
    fun reset(): List<PointerFrame> = if (active.isEmpty()) emptyList() else listOf(cancel(clock()))

    private fun addPointer(p: Pointer, now: Long): PointerFrame {
        active[p.id] = p
        val index = active.keys.indexOf(p.id)
        return frame(POINTER_DOWN or (index shl 8), now)
    }

    private fun cancel(now: Long): PointerFrame {
        val out = frame(CANCEL, now)
        active.clear()
        return out
    }

    private fun frame(action: Int, now: Long) = PointerFrame(action, downTime, now, active.values.toList())

    companion object {
        const val DOWN = 0
        const val UP = 1
        const val MOVE = 2
        const val CANCEL = 3
        const val CANCEL_OR_CLICK = 3
        const val POINTER_DOWN = 5
        const val POINTER_UP = 6
        const val TAP_MS = 40L
        const val TAP_DEDUP_MS = 300L
    }
}

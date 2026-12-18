package newera.desk.input

import android.view.InputDevice
import android.view.MotionEvent

/** Builds a touchscreen MotionEvent for a translated frame. The caller (or the shell) recycles it. */
fun PointerFrame.toMotionEvent(): MotionEvent {
    val properties = pointers.map {
        MotionEvent.PointerProperties().apply { id = it.id; toolType = MotionEvent.TOOL_TYPE_FINGER }
    }.toTypedArray()
    val coords = pointers.map {
        MotionEvent.PointerCoords().apply { x = it.x; y = it.y; pressure = 1f; size = 1f }
    }.toTypedArray()
    return MotionEvent.obtain(downTime, eventTime, action, pointers.size, properties, coords, 0, 0, 1f, 1f,
        0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
}

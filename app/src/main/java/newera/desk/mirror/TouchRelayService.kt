package newera.desk.mirror

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import carlife.phone.protocol.HardKey
import newera.desk.input.PointerFrame
import newera.desk.input.TouchTranslator

/**
 * Mirror profile only, and only after the user turns it on in Accessibility settings: replays head-unit touches on
 * the phone screen as gestures. Single-finger strokes; a stroke is sent when the finger lifts.
 */
class TouchRelayService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var path: Path? = null
    private var start = 0L

    override fun onServiceConnected() { instance = this }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    private fun handle(frame: PointerFrame) {
        val p = frame.pointers.firstOrNull() ?: return
        when (frame.action and 0xFF) {
            TouchTranslator.DOWN -> { path = Path().apply { moveTo(p.x, p.y) }; start = frame.eventTime }
            TouchTranslator.MOVE -> path?.lineTo(p.x, p.y)
            TouchTranslator.UP -> {
                val stroke = path ?: return
                stroke.lineTo(p.x, p.y)
                path = null
                val duration = (frame.eventTime - start).coerceIn(1, GestureDescription.getMaxGestureDuration())
                dispatchGesture(GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(stroke, 0, duration)).build(), null, null)
            }
            TouchTranslator.CANCEL -> path = null
        }
    }

    companion object {
        @Volatile private var instance: TouchRelayService? = null
        val enabled get() = instance != null

        fun deliver(frames: List<PointerFrame>) {
            val service = instance ?: return
            service.main.post { frames.forEach(service::handle) }
        }

        fun key(code: Int) {
            val service = instance ?: return
            val global = when (code) {
                HardKey.BACK -> GLOBAL_ACTION_BACK
                HardKey.HOME, HardKey.MAIN -> GLOBAL_ACTION_HOME
                else -> return
            }
            service.main.post { service.performGlobalAction(global) }
        }
    }
}

package com.headswap.desk.mirror

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.headswap.desk.ui.Actions

/** Short-lived, in-process handoff from the consent Activity to the selected USB accessory. */
internal object UsbMirrorAccess {
    private const val CONSENT_TIMEOUT_MS = 120_000L
    const val CONNECT = "Plug in the cable, open CarLife or CarLink, then tap Connect"
    const val SHARE_AGAIN = "Tap Connect to approve screen sharing for this USB session"
    const val ENABLE_TOUCH = "Enable NewEra USB touch control in Accessibility settings"

    class Consent(val attachment: Long, val data: Intent, val expires: Long)

    private var pending: Consent? = null

    fun attachment(context: Context): Long? = Actions.mirrorAttachment(context)

    fun captureIntent(context: Context): Intent {
        val manager = context.getSystemService(MediaProjectionManager::class.java)
        return if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else manager.createScreenCaptureIntent()
    }

    @Synchronized fun approve(attachment: Long, data: Intent) {
        pending = Consent(attachment, data, SystemClock.elapsedRealtime() + CONSENT_TIMEOUT_MS)
    }

    @Synchronized fun hasConsent(attachment: Long?): Boolean {
        val consent = pending ?: return false
        if (attachment != consent.attachment || SystemClock.elapsedRealtime() >= consent.expires) {
            pending = null
            return false
        }
        return true
    }

    @Synchronized fun take(attachment: Long?): Consent? {
        if (!hasConsent(attachment)) return null
        return pending.also { pending = null }
    }

    @Synchronized fun clear() { pending = null }
}

/** Android binds this service after the user enables it. No accessibility events or window content are requested. */
class UsbMirrorTouchService : AccessibilityService() {
    override fun onServiceConnected() { active = this }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (active === this) active = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (active === this) active = null
        super.onDestroy()
    }

    companion object {
        @Volatile private var active: UsbMirrorTouchService? = null
        val isEnabled: Boolean get() = active != null

        internal fun gesture(description: GestureDescription): Boolean =
            active?.dispatchGesture(description, null, null) == true

        internal fun navigate(action: Int): Boolean = active?.performGlobalAction(action) == true
    }
}

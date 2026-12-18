package newera.desk.cluster

import android.app.Notification
import android.content.ComponentName
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Notification access, granted by the user, lets NewEra read the playing song (media sessions) and the next maneuver
 * from navigation apps' notifications for the car's instrument cluster. Nothing is stored or sent elsewhere.
 */
class MetadataListener : NotificationListenerService() {
    private var sessions: MediaSessionManager? = null
    private var current: MediaController? = null

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { follow(it.orEmpty()) }
    private val controllerChanged = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: android.media.MediaMetadata?) { ClusterFeed.media(current) }
        override fun onPlaybackStateChanged(state: PlaybackState?) { ClusterFeed.media(current) }
        override fun onSessionDestroyed() = follow(sessions?.getActiveSessions(component()).orEmpty())
    }

    override fun onListenerConnected() {
        connected = true
        val manager = getSystemService(MediaSessionManager::class.java)
        sessions = manager
        manager.addOnActiveSessionsChangedListener(sessionsChanged, component())
        follow(manager.getActiveSessions(component()))
        activeNotifications?.forEach(::onNotificationPosted)
    }

    override fun onListenerDisconnected() {
        connected = false
        sessions?.removeOnActiveSessionsChangedListener(sessionsChanged)
        current?.unregisterCallback(controllerChanged)
        current = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in NAVIGATION) return
        val extras = sbn.notification.extras
        ClusterFeed.navigation(NavText.parse(
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        ))
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName in NAVIGATION) ClusterFeed.navigation(null)
    }

    /** Follows the playing session, else the first one. */
    private fun follow(controllers: List<MediaController>) {
        val pick = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: controllers.firstOrNull()
        if (pick?.sessionToken == current?.sessionToken) return
        current?.unregisterCallback(controllerChanged)
        current = pick
        pick?.registerCallback(controllerChanged)
        ClusterFeed.media(pick)
    }

    private fun component() = ComponentName(this, MetadataListener::class.java)

    companion object {
        @Volatile var connected = false
            private set
        val NAVIGATION = setOf(
            "com.google.android.apps.maps",
            "ru.yandex.yandexnavi",
            "ru.yandex.yandexmaps",
            "com.waze",
        )
    }
}

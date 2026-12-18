package newera.desk.cluster

import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Handler
import android.os.HandlerThread
import carlife.phone.protocol.MediaInfo
import carlife.phone.protocol.NaviTurn
import carlife.phone.sdk.ProjectionSession
import java.io.ByteArrayOutputStream

/**
 * Song and next maneuver for the car's instrument cluster. [MetadataListener] feeds it from Android's media sessions
 * and navigation notifications; [ProjectionService] attaches the running SDK session. Everything is resent when the
 * head unit (re)connects, and the playback position goes once a second while music plays.
 */
object ClusterFeed {
    private val thread = HandlerThread("newera-cluster").apply { start() }
    private val handler = Handler(thread.looper)
    private var session: ProjectionSession? = null
    private var controller: MediaController? = null
    private var song: Pair<MediaInfo, ByteArray>? = null
    private var turn: NavHint? = null
    private var turnShown = false

    fun attach(value: ProjectionSession?) = handler.post {
        session = value
        turnShown = false
        resend()
    }

    /** The head unit is ready for data again (connected or playing after a reconnect). */
    fun connected() = handler.post { turnShown = false; resend() }

    fun media(value: MediaController?) = handler.post {
        controller = value
        song = value?.metadata?.let { toSong(value.packageName, it) }
        song?.let { (info, art) -> session?.sendMediaInfo(info, art) }
        scheduleProgress()
    }

    fun navigation(hint: NavHint?) = handler.post {
        if (hint == null) {
            if (turn != null) session?.sendNaviTurn(NaviTurn.end())
            turn = null
            turnShown = false
            return@post
        }
        if (hint == turn) return@post
        turn = hint
        sendTurn()
    }

    private fun resend() {
        song?.let { (info, art) -> session?.sendMediaInfo(info, art) }
        if (turn != null) sendTurn()
        scheduleProgress()
    }

    private fun sendTurn() {
        val hint = turn ?: return
        val action = if (turnShown) NaviTurn.ACTION_UPDATE else NaviTurn.ACTION_SHOW
        if (session?.sendNaviTurn(NaviTurn(action, hint.turn, hint.road, hint.distanceMeters, hint.distanceMeters)) == true) {
            turnShown = true
        }
    }

    private val progress = object : Runnable {
        override fun run() {
            val state = controller?.playbackState ?: return
            if (state.state != PlaybackState.STATE_PLAYING) return
            session?.sendMediaProgress(state.position.coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
            handler.postDelayed(this, 1000)
        }
    }

    private fun scheduleProgress() {
        handler.removeCallbacks(progress)
        if (session != null) handler.post(progress)
    }

    private fun toSong(source: String, m: MediaMetadata): Pair<MediaInfo, ByteArray>? {
        val title = m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return null
        val info = MediaInfo(
            source = source,
            song = title,
            artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty(),
            album = m.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
            durationSeconds = (m.getLong(MediaMetadata.METADATA_KEY_DURATION) / 1000).toInt().coerceAtLeast(0),
        )
        val bitmap = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART)
        return info to (bitmap?.let(::jpeg) ?: ByteArray(0))
    }

    /** A small cover: head units accept tens of kilobytes at most. */
    private fun jpeg(source: Bitmap): ByteArray {
        val side = 200
        val scaled = if (source.width <= side && source.height <= side) source
            else Bitmap.createScaledBitmap(source, side, side * source.height / source.width.coerceAtLeast(1), true)
        return ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    }
}

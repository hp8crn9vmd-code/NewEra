package com.headswap.desk.dex

import android.media.AudioAttributes.*
import org.junit.Assert.*
import org.junit.Test

class VideoPlaybackTest {
    @Test fun onlyWhatCanBeAVideoCounts() {
        assertTrue(VideoPlayback.isVideo(USAGE_MEDIA, CONTENT_TYPE_MOVIE))
        assertTrue("a browser says nothing", VideoPlayback.isVideo(USAGE_MEDIA, CONTENT_TYPE_UNKNOWN))
        assertFalse(VideoPlayback.isVideo(USAGE_MEDIA, CONTENT_TYPE_MUSIC))
        assertFalse(VideoPlayback.isVideo(USAGE_MEDIA, CONTENT_TYPE_SPEECH))
        assertFalse(VideoPlayback.isVideo(USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, CONTENT_TYPE_UNKNOWN))
        assertFalse(VideoPlayback.isVideo(USAGE_GAME, CONTENT_TYPE_UNKNOWN))
        assertFalse(VideoPlayback.isVideo(USAGE_NOTIFICATION, CONTENT_TYPE_SONIFICATION))
    }
}

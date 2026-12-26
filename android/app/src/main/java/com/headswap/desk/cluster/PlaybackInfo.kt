package com.headswap.desk.cluster

import android.media.session.MediaController

/**
 * How a player plays, or null. The library now promises a value, but older Android answers with null when its media
 * service fails. Read directly, Kotlin trusts the promise and throws before any null check in our code is reached.
 */
internal fun MediaController.playbackInfoOrNull(): MediaController.PlaybackInfo? = playbackInfo

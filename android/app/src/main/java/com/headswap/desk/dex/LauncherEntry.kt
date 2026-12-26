package com.headswap.desk.dex

import android.content.pm.ActivityInfo

/**
 * Whether another app may start an entry that Android has just returned.
 *
 * [ActivityInfo.enabled] is left out on purpose. It repeats the manifest and not the state of today: an app that lets
 * people choose its icon ships the other icons switched off there. Android returns only what is switched on now.
 */
internal fun ActivityInfo.canBeStarted(): Boolean = exported && applicationInfo.enabled

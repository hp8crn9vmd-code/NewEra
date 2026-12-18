package com.newera.desk.link.diag

import carlife.phone.CarLifeLogger
import com.newera.desk.AppLog

/** Routes CarLife SDK log lines into the app's support log (file and logcat, not the screen). */
class SdkLog(private val phase: String) : CarLifeLogger {
    override fun info(message: String) = WLog.ev(phase, "sdk", "msg" to message)

    override fun debug(message: String) = AppLog.detail("SDK $phase: $message")

    override fun error(message: String, error: Throwable?) =
        WLog.ev(phase, "sdk-error", "msg" to message, "err" to error?.let { "${it.javaClass.simpleName}: ${it.message}" })
}

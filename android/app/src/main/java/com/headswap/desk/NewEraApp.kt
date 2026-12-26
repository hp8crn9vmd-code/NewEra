package com.headswap.desk

import android.app.Application
import androidx.work.Configuration

/**
 * Only the ads use WorkManager, to send what they could not send at once. Its database opens when they ask for it, or
 * when Android starts one of their waiting jobs, and no longer with every start of NewEra.
 */
class NewEraApp : Application(), Configuration.Provider {
    override fun getWorkManagerConfiguration(): Configuration = Configuration.Builder().build()
}

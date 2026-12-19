package com.headswap.desk.gemini

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.headswap.desk.AppLog
import com.headswap.desk.dex.DexPrefs

/**
 * Phone-only setup: binds Google's Gemini widget to NewEra once. Android asks the user for consent
 * the first time; that dialog belongs on the phone, never on the car screen.
 */
class GeminiWidgetSetupActivity : Activity() {
    private val host by lazy { GeminiWidget.host(this) }
    private var pendingId = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingId = savedInstanceState?.getInt("pending_id", -1) ?: -1
        if (savedInstanceState != null) return
        val providers = GeminiWidget.providers(this)
        when {
            providers.isEmpty() -> {
                Toast.makeText(this, "Install or update the Gemini app to use its widget.", Toast.LENGTH_LONG).show()
                finish()
            }
            providers.size == 1 -> bind(providers[0])
            else -> {
                val labels = providers.map { it.loadLabel(packageManager).ifBlank { it.provider.className.substringAfterLast('.') } }
                AlertDialog.Builder(this).setTitle("Gemini widget for the car screen")
                    .setItems(labels.toTypedArray()) { _, which -> bind(providers[which]) }
                    .setOnCancelListener { finish() }
                    .show()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("pending_id", pendingId)
    }

    private fun bind(info: AppWidgetProviderInfo) {
        val id = host.allocateAppWidgetId()
        pendingId = id
        val manager = AppWidgetManager.getInstance(this)
        if (manager.bindAppWidgetIdIfAllowed(id, info.provider)) configureOrSave(id)
        else runCatching {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider), REQUEST_BIND)
        }.onFailure { cancel() }
    }

    private fun configureOrSave(id: Int) {
        val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(id) ?: return cancel()
        if (info.configure != null) runCatching {
            host.startAppWidgetConfigureActivityForResult(this, id, 0, REQUEST_CONFIGURE, null)
        }.onFailure { save(id) } else save(id)
    }

    private fun save(id: Int) {
        val prefs = DexPrefs(this)
        val old = prefs.geminiWidgetId
        if (old > 0 && old != id) runCatching { host.deleteAppWidgetId(old) }
        prefs.geminiWidgetId = id
        pendingId = -1
        AppLog.i("GEMINI WIDGET: bound", false)
        Toast.makeText(this, "Gemini widget added to the car screen.", Toast.LENGTH_SHORT).show()
        setResult(RESULT_OK)
        finish()
    }

    private fun cancel() {
        if (pendingId > 0) runCatching { host.deleteAppWidgetId(pendingId) }
        pendingId = -1
        setResult(RESULT_CANCELED)
        finish()
    }

    @Deprecated("Platform result API; this Activity has no AndroidX dependency")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val id = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId) ?: pendingId
        if (resultCode != RESULT_OK || id <= 0) return cancel()
        when (requestCode) {
            REQUEST_BIND -> configureOrSave(id)
            REQUEST_CONFIGURE -> save(id)
        }
    }

    companion object {
        private const val REQUEST_BIND = 0x4701
        private const val REQUEST_CONFIGURE = 0x4702
    }
}

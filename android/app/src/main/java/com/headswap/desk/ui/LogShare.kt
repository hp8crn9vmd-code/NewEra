package com.headswap.desk.ui

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.widget.Toast
import com.headswap.desk.AppLog
import com.headswap.desk.BuildConfig
import com.headswap.desk.LogFiles
import com.headswap.desk.R
import java.io.File

/** Serves log files to other apps (ACTION_SEND); without AndroidX FileProvider. Read-only. */
class LogProvider : ContentProvider() {
    override fun onCreate() = true

    private fun resolve(uri: Uri): File? {
        val name = uri.lastPathSegment ?: return null
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return null
        val ctx = context ?: return null
        return File(LogShare.logDir(ctx), name).takeIf { it.isFile }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val f = resolve(uri) ?: return null
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val row = cols.map {
            when (it) {
                OpenableColumns.DISPLAY_NAME -> f.name
                OpenableColumns.SIZE -> f.length()
                else -> null
            }
        }
        return MatrixCursor(cols).apply { addRow(row) }
    }

    override fun getType(uri: Uri): String? =
        if (uri.lastPathSegment?.endsWith(".zip") == true) "application/zip" else "text/plain"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val f = resolve(uri) ?: throw java.io.FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}

object LogShare {
    const val AUTHORITY = com.headswap.desk.BuildConfig.APPLICATION_ID + ".logs"

    fun logDir(ctx: Context): File = ctx.getExternalFilesDir(null) ?: ctx.filesDir

    fun logFiles(ctx: Context): List<File> = LogFiles.list(logDir(ctx))

    fun uriFor(f: File): Uri = Uri.parse("content://$AUTHORITY/${Uri.encode(f.name)}")

    private fun shareFile(ctx: Context, f: File, mime: String, subject: String) {
        val uri = uriFor(f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            clipData = ClipData.newRawUri(f.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            ctx.startActivity(Intent.createChooser(send, subject).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            AppLog.e("could not open the share menu", e)
            Toast.makeText(ctx, ctx.getString(R.string.share_failed, e.message), Toast.LENGTH_LONG).show()
        }
    }

    /** The current log file as is. */
    fun shareLog(ctx: Context) {
        AppLog.flush()
        val f = AppLog.file?.takeIf { it.isFile } ?: logFiles(ctx).firstOrNull()
        if (f == null) {
            Toast.makeText(ctx, ctx.getString(R.string.share_no_log), Toast.LENGTH_SHORT).show()
            return
        }
        shareFile(ctx, f, "text/plain", ctx.getString(R.string.share_subject_log, f.name))
    }
}

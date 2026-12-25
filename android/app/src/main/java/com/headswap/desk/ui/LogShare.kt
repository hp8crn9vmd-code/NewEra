package com.headswap.desk.ui

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import com.headswap.desk.AppLog
import com.headswap.desk.BuildConfig
import com.headswap.desk.CarLifeState
import com.headswap.desk.R
import com.headswap.desk.aa.AaDensity
import com.headswap.desk.aa.AaPrefs
import com.headswap.desk.aa.AaState
import com.headswap.desk.link.car.CarProfile
import com.headswap.desk.link.car.CarWifi
import com.headswap.desk.link.diag.NetProbe
import com.headswap.desk.link.wifi.LanIface
import com.headswap.desk.update.UpdatePrefs
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Serves log and report files to other apps (ACTION_SEND); without AndroidX FileProvider. Read-only. */
class LogProvider : ContentProvider() {
    override fun onCreate() = true

    private fun resolve(uri: Uri): File? {
        val name = uri.lastPathSegment ?: return null
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return null
        val ctx = context ?: return null
        return LogShare.dirs(ctx).map { File(it, name) }.firstOrNull { it.isFile }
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
    private const val MAX_FILE_BYTES = 4L * 1024 * 1024
    private const val MAX_LOGS = 5
    private const val WL_MARK = " WL "

    fun logDir(ctx: Context): File = ctx.getExternalFilesDir(null) ?: ctx.filesDir

    private fun reportDir(ctx: Context): File = File(ctx.cacheDir, "reports").also { it.mkdirs() }

    fun dirs(ctx: Context): List<File> = listOf(logDir(ctx), reportDir(ctx))

    fun logFiles(ctx: Context): List<File> = logFiles(logDir(ctx))

    /** Sort by the timestamp after either prefix so an update keeps the latest sessions first. */
    internal fun logFiles(dir: File): List<File> = dir.listFiles { f ->
        f.isFile && f.name.endsWith(".log") && (f.name.startsWith("${AppLog.TAG}-") || f.name.startsWith("HeadSwapDesk-") || f.name.startsWith("headswap-"))
    }?.sortedWith(compareByDescending<File> { it.name.substringAfter('-') }.thenBy { it.name }) ?: emptyList()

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

    /** Archive: logs + device and settings info. No contacts or location. */
    fun shareReport(ctx: Context) {
        val zip = try {
            buildZip(ctx)
        } catch (e: Exception) {
            AppLog.e("could not build the report archive", e)
            Toast.makeText(ctx, ctx.getString(R.string.share_report_failed, e.message), Toast.LENGTH_LONG).show()
            return
        }
        shareFile(ctx, zip, "application/zip", ctx.getString(R.string.share_subject_report))
    }

    /** Archive to "Downloads" (MediaStore, no permissions); on failure - the "Share" menu. */
    fun saveZip(ctx: Context) {
        val zip = try {
            buildZip(ctx)
        } catch (e: Exception) {
            AppLog.e("could not build the archive", e)
            Toast.makeText(ctx, ctx.getString(R.string.share_zip_failed, e.message), Toast.LENGTH_LONG).show()
            return
        }
        try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, zip.name)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/")
            }
            val dst = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw java.io.IOException("MediaStore did not create the file")
            ctx.contentResolver.openOutputStream(dst)!!.use { out -> zip.inputStream().use { it.copyTo(out) } }
            AppLog.i("archive saved to Downloads: ${zip.name}")
            Toast.makeText(ctx, ctx.getString(R.string.share_saved, zip.name), Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            AppLog.e("could not save to Downloads, sharing the file", e)
            shareFile(ctx, zip, "application/zip", ctx.getString(R.string.share_subject_archive))
        }
    }

    private fun buildZip(ctx: Context): File {
        AppLog.flush()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val dir = reportDir(ctx)
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "${AppLog.TAG}-$stamp.zip")
        ZipOutputStream(out.outputStream().buffered()).use { z ->
            z.putNextEntry(ZipEntry("device.txt"))
            z.write(deviceInfo(ctx).toByteArray(Charsets.UTF_8))
            z.closeEntry()
            val files = logFiles(ctx).take(MAX_LOGS)
            for (f in files) {
                z.putNextEntry(ZipEntry("logs/${f.name}"))
                copyTail(f, z)
                z.closeEntry()
            }
            z.putNextEntry(ZipEntry("wireless.log"))
            z.write(wirelessLog(files.reversed().map { f -> f.name to f.useLines { wirelessLines(it).toList() } }).toByteArray(Charsets.UTF_8))
            z.closeEntry()
        }
        return out
    }

    /**
     * wireless.log: for each file (oldest to newest) a line `== name` and its WL lines; empty everywhere - "no WL
     * lines".
     */
    fun wirelessLog(files: List<Pair<String, List<String>>>): String {
        val sb = StringBuilder()
        var any = false
        for ((name, lines) in files) {
            sb.append("== ").append(name).append('\n')
            for (l in wirelessLines(lines)) {
                sb.append(l).append('\n')
                any = true
            }
        }
        return if (any) sb.toString() else "no WL lines\n"
    }

    /** Wireless lines: `HH:mm:ss.SSS WL <phase> ...`, the marker is searched with spaces around it. */
    fun wirelessLines(lines: Sequence<String>): Sequence<String> = lines.filter { WL_MARK in it }

    fun wirelessLines(lines: List<String>): List<String> = wirelessLines(lines.asSequence()).toList()

    /** The whole file or only the last MAX_FILE_BYTES (hexdumps bloat the log). */
    private fun copyTail(f: File, to: java.io.OutputStream) {
        RandomAccessFile(f, "r").use { raf ->
            val len = raf.length()
            if (len > MAX_FILE_BYTES) {
                raf.seek(len - MAX_FILE_BYTES)
                to.write("[... the beginning is cut, showing the last ${MAX_FILE_BYTES / 1024} KiB ...]\n".toByteArray())
            }
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = raf.read(buf)
                if (n <= 0) break
                to.write(buf, 0, n)
            }
        }
    }

    fun deviceInfo(ctx: Context): String {
        val aa = AaPrefs(ctx)
        val upd = UpdatePrefs(ctx)
        val ver = try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
        } catch (_: Exception) {
            "?"
        }
        return buildString {
            appendLine("${AppLog.TAG} $ver")
            appendLine("Time: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ${Build.DISPLAY}")
            appendLine("Uptime: ${SystemClock.elapsedRealtime() / 1000} s")
            appendLine()
            appendLine("Bridge settings")
            appendLine("  video: ${if (aa.transcode) "transcoding" else "passthrough"}")
            appendLine("  video resolution: chosen ${aa.videoGeometry.label}, in the session: ${CarLifeState.videoMode?.describe(CarLifeState.densityOverride) ?: "there was no session"}")
            appendLine("  AA interface scale: ${if (aa.aaDensity == AaDensity.AUTO) "auto" else "${aa.aaDensity} dpi"}")
            appendLine("  frame rate: ${aa.fpsSetting.name}")
            appendLine("  audio over USB: ${aa.usbAudio}")
            appendLine("  music sample rate: ${aa.musicRate.name}")
            appendLine("  music packet size: ${aa.mediaChunk.name}")
            appendLine("  voice packet size: ${aa.voiceChunk.name}")
            appendLine("  silence before a prompt: ${aa.ttsPreroll.name}")
            appendLine("  touch decimation: ${aa.touchDecimation.name}")
            appendLine("  my car: ${aa.carPreset?.let { "${it.name}${if (aa.carSettings == it.settings) "" else ", settings changed manually"}" } ?: "not chosen"}")
            appendLine("  certificate: ${aa.certSet}")
            appendLine("  microphone: ${aa.micMode.label}, MODULE_STATUS VR: ${aa.micVrStatus}")
            appendLine("  update check: ${upd.enabled}, on GitHub: ${upd.release()?.version ?: "not checked"}")
            appendLine("  metadata: music ${aa.metaMusic}, navigation ${aa.metaNavi}, field 6 of NAVI_NEXT_TURN_INFO: ${aa.naviField6}, progress in ${if (aa.progressSeconds) "s" else "ms"}")
            appendLine()
            appendLine("HU data and state")
            appendLine(CarLifeState.summary())
            appendLine(AaState.summary())
            appendLine()
            appendLine("Wireless")
            appendLine("  beta: ${BuildConfig.WIRELESS_BETA}")
            appendLine("  ACCESS_LOCAL_NETWORK: ${NetProbe.localNetworkGranted(ctx)}")
            appendLine("  networks: ${lanText()}")
            appendLine("  mode: ${CarLifeState.wireless ?: "off"}")
            appendLine("  Bluetooth carlife: ${CarLifeState.btProbe ?: "not started"}")
            val car = CarProfile(ctx)      // without MAC and name
            appendLine("  car: ${if (car.isSet) "chosen (CDM id ${car.cdmAssociationId})" else "not chosen"}")
            if (car.isSet) appendLine("  car connection: ${car.connMode}")
            appendLine("  Bluetooth trigger: ${if (CarProfile.triggerEnabled(ctx)) "on" else "off"}")
            appendLine("  auto: ${if (CarLifeState.carAuto) "yes" else "no"}")
            appendLine("  car Wi-Fi: ${if (CarWifi(ctx).isSet) "set" else "not set"}")      // without SSID and password
            appendLine("  car network: ${CarLifeState.carNet}")
        }
    }

    private fun lanText(): String = try {
        LanIface.scan().joinToString(", ").ifEmpty { "none" }
    } catch (e: Exception) {
        "error ${e.javaClass.simpleName}"
    }

    /** Clear: delete old headswap-*.log files (keep the current one). */
    fun deleteOldLogs(ctx: Context): Int {
        val cur = AppLog.file
        var n = 0
        for (f in logFiles(ctx)) if (f != cur && f.delete()) n++
        return n
    }

    fun sizeText(ctx: Context, f: File?): String {
        val b = f?.length() ?: return "—"
        return if (b >= 1024 * 1024) ctx.getString(R.string.share_size_mib, "%.1f".format(Locale.US, b / 1048576.0))
        else ctx.getString(R.string.share_size_kib, (b / 1024).toString())
    }
}

package com.headswap.desk.update

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream
import java.net.URL

/** Serves verified APKs to the system installer (see res/xml/component_apk_paths.xml). */
class ComponentApkProvider : FileProvider()

data class PreparedComponent(val version: String, val code: Long, val file: File)

/** Download and install helpers for NewEra's own in-app updates. */
internal object ComponentPackages {
    fun dir(ctx: Context) = File(ctx.cacheDir, "verified-components").apply { mkdirs() }

    /** Follows GitHub release-asset redirects, but only to GitHub's own download hosts. */
    fun <T> fetch(address: String, read: (InputStream) -> T): T {
        var result: Result<T>? = null
        fetch(address, 0) { _, body -> result = Result.success(read(body)) }
        return checkNotNull(result).getOrThrow()
    }

    /** The same from the byte [offset] on. The first value for [read] is where the answer really begins. */
    fun fetch(address: String, offset: Long, read: (start: Long, body: InputStream) -> Unit) {
        var url = URL(address)
        for (hop in 0..4) {
            require(url.protocol == "https" && url.userInfo == null && url.port in listOf(-1, 443) &&
                url.host in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")) {
                "Unknown download address."
            }
            val conn = ReleaseFeed.connection(url)
            try {
                if (offset > 0) conn.setRequestProperty("Range", "bytes=$offset-")
                when (val status = conn.responseCode) {
                    200 -> return conn.inputStream.use { read(0, it) }
                    206 -> return conn.inputStream.use { read(rangeStart(conn.getHeaderField("Content-Range")), it) }
                    301, 302, 303, 307, 308 -> url = URL(url, checkNotNull(conn.getHeaderField("Location")))
                    else -> throw GitHubAnswer(status)
                }
            } finally { conn.disconnect() }
        }
        error("Too many GitHub redirects.")
    }

    /** "bytes 100-199/2000" begins at 100. */
    internal fun rangeStart(header: String?): Long =
        Regex("""bytes (\d+)-.*""").matchEntire(header.orEmpty())?.groupValues?.get(1)?.toLongOrNull() ?: -1

    fun kept(ctx: Context, sha: String): File? = File(dir(ctx), "$sha.apk").takeIf { it.isFile }

    /** Puts a fully verified APK where the system installer can read it through [installerIntent]. */
    fun keepVerified(ctx: Context, file: File, sha: String): File {
        val final = File(dir(ctx), "$sha.apk")
        check(file.renameTo(final)) { "Couldn't save the verified APK." }
        // The installer can still hold a URI from another Activity instance.
        dir(ctx).listFiles()?.filter { it != final && it.lastModified() < System.currentTimeMillis() - 86_400_000 }
            ?.forEach { it.delete() }
        return final
    }

    fun installerIntent(ctx: Context, apk: PreparedComponent): Intent {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.components", apk.file)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            // Without EXTRA_RETURN_RESULT: Android itself says how the installation ended, also why it failed.
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val handler = ctx.packageManager.queryIntentActivities(intent, PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY)
            .firstOrNull()?.activityInfo ?: error("The system APK installer is unavailable.")
        return intent.setComponent(ComponentName(handler.packageName, handler.name))
    }
}

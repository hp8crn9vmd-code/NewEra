package com.headswap.desk.update

import android.content.Context
import android.content.pm.PackageManager
import com.headswap.desk.AppLog
import com.headswap.desk.BuildConfig
import java.io.File
import java.security.MessageDigest

/**
 * Downloads a NewEra release APK inside the app and hands it to the system installer.
 * The APK must match the release checksum, this package name, this app's signing key and
 * a newer version code, so only a genuine NewEra update can replace the installed app.
 */
internal object SelfUpdate {
    const val MAX_BYTES = 200L * 1024 * 1024
    private const val STEP = 256L * 1024
    private const val SPARE_BYTES = 20L * 1024 * 1024
    private const val TEMP_PREFIX = "newera-"
    private const val APK = ".apk"

    /** Parses the `sha256  name` lines the release workflow publishes in SHA256SUMS.txt. */
    fun checksumFor(sums: String, name: String): String? = sums.lineSequence()
        .map { it.trim().split(Regex("\\s+"), limit = 2) }
        .firstOrNull { it.size == 2 && it[1].removePrefix("*") == name && it[0].matches(Regex("[0-9a-fA-F]{64}")) }
        ?.get(0)?.lowercase()

    fun sumsUrl(rel: UpdateLogic.Release) = "https://github.com/${UpdateLogic.REPO}/releases/download/${rel.tag}/SHA256SUMS.txt"

    fun download(ctx: Context, rel: UpdateLogic.Release, cancelled: () -> Boolean, progress: (Long) -> Unit): PreparedComponent {
        val sums = ComponentPackages.fetch(sumsUrl(rel)) { it.readNBytes(64 * 1024).toString(Charsets.UTF_8) }
        val expected = checkNotNull(checksumFor(sums, rel.apkName)) { "The release has no checksum for ${rel.apkName}." }
        // The installer was closed the last time: the same file, checked again, is as good as a new download.
        ComponentPackages.kept(ctx, expected)?.let { file ->
            runCatching { check(sha256(file) == expected); return verify(ctx, file, rel) }
            file.delete()
        }
        // Android keeps a copy of its own while it installs.
        check(ctx.cacheDir.usableSpace > rel.bytes * 2 + SPARE_BYTES) { "There is not enough free storage on the phone." }
        val temp = File.createTempFile(TEMP_PREFIX, APK, ctx.cacheDir)
        try {
            var shown = -1L
            val load = ResumingDownload(MAX_BYTES, cancelled = cancelled) { offset, read -> ComponentPackages.fetch(rel.apkUrl, offset, read) }
            val sha = load.into(temp) { count -> if (count / STEP != shown) { shown = count / STEP; progress(count) } }
            if (load.interruptions > 0) AppLog.i("NewEra update: the download went on after ${load.interruptions} interruptions", ui = false)
            check(sha == expected) { "The downloaded APK doesn't match the release checksum." }
            val apk = verify(ctx, temp, rel)
            return apk.copy(file = ComponentPackages.keepVerified(ctx, temp, sha))
        } finally { temp.delete() }
    }

    /**
     * Frees what finished updates leave behind, up to 200 MB each: a download that the process did not survive, and an
     * update that is installed by now. [startedAt]: nothing newer than this process is touched.
     */
    fun cleanUp(ctx: Context, startedAt: Long) = cleanUp(ctx.cacheDir, ComponentPackages.dir(ctx), startedAt) { file ->
        ctx.packageManager.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(0))?.longVersionCode
    }

    internal fun cleanUp(cache: File, verified: File, startedAt: Long, versionOf: (File) -> Long?): Int {
        val unfinished = cache.listFiles { f -> f.isFile && f.name.startsWith(TEMP_PREFIX) && f.name.endsWith(APK) }.orEmpty()
        val installed = verified.listFiles { f -> f.isFile && f.name.endsWith(APK) }.orEmpty()
            .filter { (versionOf(it) ?: 0) <= BuildConfig.VERSION_CODE }
        return (unfinished.toList() + installed).count { it.lastModified() < startedAt && it.delete() }
    }

    private fun hex(hash: MessageDigest) = hash.digest().joinToString("") { "%02x".format(it) }

    private fun sha256(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val size = input.read(buffer); if (size < 0) break; hash.update(buffer, 0, size) }
        }
        return hex(hash)
    }

    private fun verify(ctx: Context, file: File, rel: UpdateLogic.Release): PreparedComponent {
        val pm = ctx.packageManager
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        val apk = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: error("The file is not a signed APK.")
        check(apk.packageName == ctx.packageName) { "The APK is not NewEra." }
        val mine = pm.getPackageInfo(ctx.packageName, flags).signingInfo?.apkContentsSigners?.toSet().orEmpty()
        val theirs = apk.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        check(mine.isNotEmpty() && theirs == mine) { "The APK is not signed with the NewEra key." }
        check(apk.longVersionCode > BuildConfig.VERSION_CODE) { "This version is already installed." }
        check(apk.versionName == rel.version) { "The APK version doesn't match the release." }
        return PreparedComponent(rel.version, apk.longVersionCode, file)
    }
}

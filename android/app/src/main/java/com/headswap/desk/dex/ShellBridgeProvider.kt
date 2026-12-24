package com.headswap.desk.dex

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.Os
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException

/**
 * Lets the ADB shell read and write the few activation files it used to reach with `run-as`.
 * Guarded twice: the DUMP permission in the manifest, and the shell UID checked here.
 */
class ShellBridgeProvider : ContentProvider() {
    override fun onCreate() = true

    private fun requireShell() {
        if (Binder.getCallingUid() != ShellBridgePolicy.SHELL_UID) throw SecurityException("Shell access only")
    }

    private fun pathOf(uri: Uri): String =
        ShellBridgePolicy.path(uri.authority, uri.encodedPath) ?: throw FileNotFoundException("Not available")

    private fun dataDir(): File = requireNotNull(context).dataDir

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        requireShell()
        val path = pathOf(uri)
        return when (mode) {
            "r" -> pipeOut(read(path))
            "w", "wt" -> {
                if (!ShellBridgePolicy.writable(path)) throw SecurityException("Read only")
                pipeIn(File(dataDir(), path))
            }
            else -> throw FileNotFoundException("Unsupported mode")
        }
    }

    private fun read(path: String): ByteArray {
        if (path == ShellBridgePolicy.UID) return Process.myUid().toString().toByteArray()
        var file = File(dataDir(), path)
        if (path == ShellBridgePolicy.HUD_PREFERENCES) {
            // SharedPreferences restores the backup first if its last write was interrupted.
            val backup = File(file.path + ".bak")
            if (backup.exists()) file = backup
            if (!file.exists()) return "<map/>".toByteArray()
        }
        if (!file.isFile || file.length() > ShellBridgePolicy.MAX_BYTES) throw FileNotFoundException("Not available")
        return file.readBytes()
    }

    private fun pipeOut(data: ByteArray): ParcelFileDescriptor {
        val (reader, writer) = ParcelFileDescriptor.createPipe()
        Thread({
            ParcelFileDescriptor.AutoCloseOutputStream(writer).use { runCatching { it.write(data) } }
        }, "shell-bridge-read").apply { isDaemon = true }.start()
        return reader
    }

    /** Collects the whole write, then replaces the file atomically with owner-only access. */
    private fun pipeIn(target: File): ParcelFileDescriptor {
        val (reader, writer) = ParcelFileDescriptor.createPipe()
        Thread({
            ParcelFileDescriptor.AutoCloseInputStream(reader).use { input ->
                runCatching {
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(4096)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        check(out.size() + count <= ShellBridgePolicy.MAX_BYTES) { "Oversized write" }
                        out.write(buffer, 0, count)
                    }
                    val temporary = File(target.path + ".tmp")
                    temporary.writeBytes(out.toByteArray())
                    Os.chmod(temporary.path, 0x180) // 0600
                    check(temporary.renameTo(target)) { "Couldn't replace the file" }
                }.onFailure { File(target.path + ".tmp").delete() }
            }
        }, "shell-bridge-write").apply { isDaemon = true }.start()
        return writer
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        requireShell()
        val path = pathOf(uri)
        if (!ShellBridgePolicy.writable(path)) throw SecurityException("Read only")
        val file = File(dataDir(), path)
        File(file.path + ".tmp").delete()
        return if (file.delete()) 1 else 0
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}

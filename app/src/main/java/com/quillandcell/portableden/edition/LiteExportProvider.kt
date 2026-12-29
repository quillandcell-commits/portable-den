package com.quillandcell.portableden.edition

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import com.quillandcell.portableden.saves.BackupArchive
import com.quillandcell.portableden.saves.BackupContent
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileNotFoundException
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Lite only (declared in src/lite/AndroidManifest.xml): hands Portable Den one backup .zip of
 * everything Lite has (saves, save states, settings, favourites, folder list; never games), so
 * "Your saves come with you". Answers nobody but the genuine Portable Den: the caller's package
 * name and signing certificate are both checked. Read-only; nothing else is exposed.
 */
class LiteExportProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException()
        if (mode != "r") throw SecurityException("Read only")
        val callers = ctx.packageManager.getPackagesForUid(Binder.getCallingUid()).orEmpty()
        if (Edition.FULL_PACKAGE !in callers || !Edition.fullInstalled(ctx)) throw SecurityException("Only Portable Den can read this")
        val app = ctx.applicationContext as Application
        // Never more than Portable Den will take in, and never so much that the phone runs out of room:
        // the .zip is built in the cache, so leave a good margin free there.
        val room = app.cacheDir.usableSpace - SPARE_BYTES
        val cap = minOf(BackupArchive.MAX_TOTAL_BYTES, room)
        if (cap <= 0) throw FileNotFoundException("Not enough free space to pack Lite's saves.")
        val temp = File.createTempFile("lite-export", ".zip", app.cacheDir) // one file per request
        val identity = Binder.clearCallingIdentity()
        try {
            runBlocking {
                val content = BackupContent(app)
                CappedOutput(temp.outputStream(), cap).use { BackupArchive.write(app.filesDir, it, content.titles(), content.config()) }
            }
            // The open descriptor keeps the file readable after it's deleted here.
            return ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).also { temp.delete() }
        } catch (e: Exception) {
            temp.delete()
            throw FileNotFoundException("Couldn't pack Lite's saves: ${e.message}")
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    /** Stops the export once it reaches [cap] bytes (the half-written file is then deleted). */
    private class CappedOutput(out: OutputStream, private val cap: Long) : FilterOutputStream(out) {
        private var written = 0L
        private fun count(n: Int) { written += n; if (written > cap) throw IOException("Lite's saves are too large to copy over.") }
        override fun write(b: Int) { count(1); out.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) { count(len); out.write(b, off, len) }
    }

    private companion object { const val SPARE_BYTES = 512L * 1024 * 1024 }

    override fun getType(uri: Uri) = "application/zip"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}

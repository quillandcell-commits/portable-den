package com.quillandcell.portableden.disc

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.quillandcell.portableden.bridge.ChdDisc
import java.io.File
import java.io.FileInputStream

/** Everything that touches real files: probing through SAF, icons and the core's own files. */
object GameFiles {
    /** The core's memory stick: saves, texture packs, cheats and installed homebrew live under it. */
    fun memoryStick(filesDir: File) = File(filesDir, "saves")
    fun installedDir(filesDir: File) = File(memoryStick(filesDir), "PSP/GAME")
    fun saveDataDir(filesDir: File) = File(memoryStick(filesDir), "PSP/SAVEDATA")
    fun iconFile(filesDir: File, saveKey: String) = File(filesDir, "icons/$saveKey.png")

    fun displayName(resolver: ContentResolver, uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
    }

    fun probe(resolver: ContentResolver, uri: Uri): DiscInfo? {
        val pfd = if (uri.scheme == "file") ParcelFileDescriptor.open(File(uri.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
        else resolver.openFileDescriptor(uri, "r") ?: return null
        return pfd.use { p ->
            FileInputStream(p.fileDescriptor).channel.let { ch ->
                DiscProbe.probe(RawReader(ch)) { ChdDisc.open(p.fd)?.let { ChdReader(it) } }
            }
        }
    }

    private class ChdReader(private val disc: ChdDisc) : DiscReader {
        override val size = Long.MAX_VALUE
        override fun read(pos: Long, out: ByteArray, len: Int) = disc.read(pos, out, len).coerceAtLeast(0)
        override fun close() = disc.close()
    }

    fun saveIcon(filesDir: File, saveKey: String, icon: ByteArray?) {
        if (icon == null) return
        val f = iconFile(filesDir, saveKey)
        if (f.length() == icon.size.toLong()) return
        f.parentFile?.mkdirs()
        f.writeBytes(icon)
    }

    /** Copies the core's own support files (fonts, compatibility list) out of the APK once per version. */
    fun prepareSystem(context: Context, versionCode: Long): File {
        val system = File(context.filesDir, "system").apply { mkdirs() }
        val stamp = File(system, ".version")
        if (runCatching { stamp.readText() }.getOrNull() == versionCode.toString()) return system
        fun copy(asset: String, to: File) {
            val children = context.assets.list(asset).orEmpty()
            if (children.isEmpty()) {
                to.parentFile?.mkdirs()
                context.assets.open(asset).use { i -> to.outputStream().use { i.copyTo(it) } }
            } else children.forEach { copy("$asset/$it", File(to, it)) }
        }
        copy("core", File(system, "PPSSPP"))
        stamp.writeText(versionCode.toString())
        return system
    }
}

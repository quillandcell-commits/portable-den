package com.quillandcell.portableden.emu

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.quillandcell.portableden.bridge.NativeBridge
import java.io.File
import java.io.OutputStream

/** Saves the game's picture (without on-screen buttons or filters) where the gallery app finds it. */
object Screenshots {
    fun save(context: Context, title: String): Boolean {
        val frame = NativeBridge.captureFrame() ?: return false
        val bmp = Bitmap.createBitmap(frame.argb, frame.width, frame.height, Bitmap.Config.ARGB_8888)
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
        val name = title.replace(Regex("""[^\w \-]"""), "").trim().take(40).ifEmpty { "Game" } + " $stamp.png"
        fun write(out: OutputStream) = out.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Portable Den")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            return context.contentResolver.openOutputStream(uri)?.let { write(it) } ?: false
        }
        // Android 8-9: the app's own Pictures folder needs no storage permission.
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: return false
        val f = File(dir, name)
        val ok = write(f.outputStream())
        MediaScannerConnection.scanFile(context, arrayOf(f.path), null, null)
        return ok
    }
}

package com.quillandcell.portableden.art

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import com.quillandcell.portableden.data.Game
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/**
 * Cover pictures kept inside the app: ones the player set by hand (files/covers) and box art downloaded
 * from the libretro-thumbnails collection (files/boxart). [download] is the only code in Portable Den that
 * uses the internet. It asks GitHub's server for one picture by the game's name and sends nothing else.
 */
class CoverStore(private val context: Context) {
    private val chosen = File(context.filesDir, "covers")
    private val boxArt = File(context.filesDir, "boxart")

    val index: CoverIndex by lazy { context.assets.open("covers.tsv").bufferedReader().useLines { CoverIndex(it) } }

    // ------------------------------------------------------------- the player's own pictures
    /** Copies a picture in (shared links stop working after a while). @return its address, or null if unreadable. */
    fun keep(game: Game, picture: Uri): Uri? {
        val file = File(chosen, "${game.id}-${System.currentTimeMillis()}.jpg")
        return if (save(runCatching { decode(picture) }.getOrNull(), file)) Uri.fromFile(file) else null
    }

    /** Deletes our copy of a hand-picked cover that is no longer used. */
    fun forget(game: Game) {
        val old = game.customArtUri?.let(Uri::parse)?.takeIf { it.scheme == "file" }?.path?.let(::File) ?: return
        if (old.parentFile == chosen) old.delete()
    }

    // ------------------------------------------------------------- box art
    /** The picture name for a game, or null when the list has no match. Homebrew is never guessed. */
    fun match(game: Game): String? =
        if (game.homebrew) null else index.find(game.gameCode, listOf(game.fileName.substringBeforeLast('.'), game.headerTitle, game.displayTitle))

    fun cached(name: String): Uri? = cacheFile(name).takeIf { it.isFile }?.let(Uri::fromFile)

    fun cacheBytes(): Long = boxArt.listFiles().orEmpty().sumOf { it.length() }

    fun clearCache() { boxArt.listFiles().orEmpty().forEach { it.delete() } }

    /** True on Wi-Fi and other connections that don't count against a data plan. */
    fun onUnmeteredNetwork(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.getNetworkCapabilities(cm.activeNetwork ?: return false)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }

    /** Downloads one picture unless it's already here. @throws IOException when there's no connection. */
    fun download(name: String): Uri {
        cached(name)?.let { return it }
        val c = URL(CoverIndex.address(name)).openConnection() as HttpsURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.useCaches = false
            c.instanceFollowRedirects = false
            // Android's default would name the phone model.
            c.setRequestProperty("User-Agent", "PortableDen")
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val bytes = c.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_BYTES) throw IOException("Picture too large")
                }
                out.toByteArray()
            }
            val file = cacheFile(name)
            if (!save(decode(bytes), file)) throw IOException("Not a picture")
            return Uri.fromFile(file)
        } finally {
            c.disconnect()
        }
    }

    private fun cacheFile(name: String): File =
        File(boxArt, MessageDigest.getInstance("SHA-1").digest(name.toByteArray()).joinToString("") { "%02x".format(it) } + ".jpg")

    /** Written to a side file first, so a half-written picture is never used. */
    private fun save(bmp: Bitmap?, file: File): Boolean {
        if (bmp == null) return false
        val part = File(file.path + ".part")
        val ok = runCatching {
            file.parentFile?.mkdirs()
            part.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) } && part.renameTo(file)
        }.getOrDefault(false)
        if (!ok) part.delete()
        return ok
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample(o) })
    }

    private fun decode(uri: Uri): Bitmap? {
        val r = context.contentResolver
        if (Build.VERSION.SDK_INT >= 28) { // also turns camera photos the right way up
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(r, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val (w, h) = info.size.width to info.size.height
                val f = MAX_SIDE.toFloat() / maxOf(w, h)
                if (f < 1f) d.setTargetSize((w * f).toInt().coerceAtLeast(1), (h * f).toInt().coerceAtLeast(1))
            }
        }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        return r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample(o) }) }
    }

    private fun sample(o: BitmapFactory.Options): Int {
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / s > MAX_SIDE) s *= 2
        return s
    }

    companion object {
        private const val MAX_SIDE = 900
        private const val MAX_BYTES = 12 * 1024 * 1024
    }
}

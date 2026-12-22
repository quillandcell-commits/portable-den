package com.quillandcell.portableden.disc

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import org.apache.commons.compress.MemoryLimitException
import org.apache.commons.compress.PasswordRequiredException
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException

/**
 * Games kept in a .zip or .7z. The core needs to jump around in a disc, so a packed disc is
 * unpacked once into the app's cache and kept for the next time; the games played longest ago make
 * room when space runs short. Programs (homebrew) write files next to themselves, so those are
 * installed on the memory stick instead, where nothing is ever cleared automatically.
 */
class ArchiveStore(private val context: Context) {
    class UnpackError(message: String) : IOException(message)

    private val root = File(context.cacheDir, "unpacked")

    fun usedBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    fun clear() { root.deleteRecursively() }

    fun <T> read(uri: Uri, fileName: String, block: (Archive) -> T): T {
        val pfd = if (uri.scheme == "file") ParcelFileDescriptor.open(File(uri.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
        else context.contentResolver.openFileDescriptor(uri, "r") ?: throw UnpackError("Couldn't open $fileName.")
        return pfd.use { p -> FileInputStream(p.fileDescriptor).use { f -> Archive.open(f.channel, fileName).use(block) } }
    }

    fun probe(uri: Uri, fileName: String): ArchivedGame? = read(uri, fileName) { ArchiveProbe.probe(it) }

    /**
     * The file to start for a packed game, unpacking or installing it first if needed.
     * @param progress 0..100 while unpacking  @param cancelled checked while unpacking
     */
    fun open(uri: Uri, fileName: String, size: Long, modified: Long, progress: (Int) -> Unit, cancelled: () -> Boolean): File {
        val key = MessageDigest.getInstance("SHA-1").digest("$uri|$size|$modified".toByteArray()).take(10).joinToString("") { "%02x".format(it) }
        val dir = File(root, key)
        val done = File(dir, MARKER)
        if (done.isFile) {
            val f = File(done.readText().trim())
            if (f.isFile) { done.setLastModified(System.currentTimeMillis()); return f }
        }
        dir.deleteRecursively()
        root.listFiles { f -> f.name.endsWith(PARTIAL) }?.forEach { it.deleteRecursively() }
        val partial = File(root, key + PARTIAL).apply { mkdirs() }
        try {
            val start = read(uri, fileName) { archive ->
                val entry = ArchiveProbe.pick(archive.entries) ?: throw UnpackError("$fileName has no game inside that Portable Den can play.")
                if (entry.name.substringAfterLast('.').lowercase() in PROGRAMS) {
                    install(archive, entry, fileName, partial, progress, cancelled)
                } else {
                    makeRoom(entry.size)
                    val out = File(partial, "game." + entry.name.substringAfterLast('.').lowercase())
                    archive.open(entry).use { copy(it, out, Progress(entry.size, progress), cancelled) }
                    File(dir, out.name)
                }
            }
            File(partial, MARKER).writeText(start.path)
            if (!partial.renameTo(dir)) throw UnpackError("Couldn't finish unpacking $fileName.")
            return start
        } catch (e: OutOfMemoryError) {
            throw UnpackError(tooBig(fileName))
        } catch (e: Exception) {
            throw friendly(e, fileName)
        } finally {
            partial.deleteRecursively()
        }
    }

    /**
     * Copies a program and the files beside it into PSP/GAME. Files the program wrote before
     * (settings, scores) stay; new files go over the old ones.
     */
    private fun install(archive: Archive, start: Archive.Entry, fileName: String, tmp: File, progress: (Int) -> Unit, cancelled: () -> Boolean): File {
        val prefix = start.name.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        val inner = prefix.trimEnd('/').substringAfterLast('/')
        val name = (if (inner.isEmpty() || inner.equals("GAME", true)) fileName.substringBeforeLast('.') else inner)
            .replace(Regex("""[^\w \-.()]"""), "_").trim('.', ' ').ifEmpty { "Homebrew" }
        val wanted = archive.entries.filter { it.name.startsWith(prefix) && Archive.isSafe(it.name) }
        val total = wanted.sumOf { it.size.coerceAtLeast(0) }
        needSpace(total)
        val meter = Progress(total, progress)
        archive.forEach({ it.name.startsWith(prefix) && Archive.isSafe(it.name) }) { e, input ->
            copy(input, File(tmp, "files/" + e.name.removePrefix(prefix)), meter, cancelled)
        }
        val target = File(GameFiles.installedDir(context.filesDir), name)
        val files = File(tmp, "files")
        files.walkTopDown().filter { it.isFile }.forEach { f ->
            val to = File(target, f.relativeTo(files).path)
            to.parentFile?.mkdirs()
            if (to.exists()) to.delete()
            if (!f.renameTo(to)) f.copyTo(to, overwrite = true)
        }
        files.deleteRecursively()
        return File(target, start.name.removePrefix(prefix))
    }

    private class Progress(private val total: Long, private val report: (Int) -> Unit) {
        private var done = 0L
        private var last = -1
        fun add(n: Int) {
            done += n
            val pct = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
            if (pct != last) { last = pct; report(pct) }
        }
    }

    private fun copy(input: java.io.InputStream, to: File, meter: Progress, cancelled: () -> Boolean) {
        to.parentFile?.mkdirs()
        val buf = ByteArray(256 * 1024)
        to.outputStream().use { out ->
            while (true) {
                if (cancelled()) throw CancellationException("Unpacking stopped")
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                meter.add(n)
            }
        }
    }

    private fun makeRoom(needed: Long) {
        val games = root.listFiles { f -> f.isDirectory && !f.name.endsWith(PARTIAL) }.orEmpty()
            .map { d -> Triple(d, File(d, MARKER).lastModified(), d.walkTopDown().filter { it.isFile }.sumOf { it.length() }) }.sortedBy { it.second }
        var used = games.sumOf { it.third }
        for ((d, _, size) in games) {
            if (used + needed <= LIMIT && root.usableSpace > needed + SPARE) break
            d.deleteRecursively(); used -= size
        }
        needSpace(needed)
    }

    private fun needSpace(bytes: Long) {
        if (root.usableSpace < bytes + SPARE) throw UnpackError(
            "This game needs %.1f GB of free space to unpack, and the phone has %.1f GB. Free some space, or keep the game as a .chd, which plays without unpacking."
                .format((bytes + SPARE) / 1e9, root.usableSpace / 1e9))
    }

    private fun tooBig(name: String) = "$name was packed with settings that need too much memory for this phone. Pack it again with normal settings, or use .chd."

    private fun friendly(e: Exception, name: String): Exception = when {
        e is UnpackError || e is CancellationException -> e
        e is PasswordRequiredException || e.message?.contains("password", true) == true ->
            UnpackError("$name is password-protected, or uses a compression Portable Den can't open. Extract it on a computer first.")
        e is MemoryLimitException -> UnpackError(tooBig(name))
        e.message?.contains("ENOSPC") == true -> UnpackError("The phone ran out of space while unpacking $name.")
        else -> UnpackError("$name is damaged or incomplete.")
    }

    private companion object {
        const val MARKER = ".start"
        const val PARTIAL = ".partial"
        const val LIMIT = 8_000_000_000L
        const val SPARE = 200_000_000L
        val PROGRAMS = setOf("pbp", "elf", "prx")
    }
}

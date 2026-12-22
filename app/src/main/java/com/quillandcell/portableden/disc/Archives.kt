package com.quillandcell.portableden.disc

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZFileOptions
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.nio.channels.SeekableByteChannel

/** A .zip or .7z the player owns. Reads entries on demand; the channel stays the caller's to close. */
@Suppress("DEPRECATION") // the plain constructors work in every version of the library
class Archive private constructor(private val zip: ZipFile?, private val seven: SevenZFile?) : Closeable {

    class Entry(val name: String, val size: Long, internal val raw: Any)

    val entries: List<Entry> =
        if (zip != null) zip.entries.asSequence().filter { !it.isDirectory && !it.isUnixSymlink }.map { Entry(clean(it.name), it.size, it) }.toList()
        else seven!!.entries.filter { !it.isDirectory && it.hasStream() }.map { Entry(clean(it.name.orEmpty()), it.size, it) }

    fun open(e: Entry): InputStream {
        if (zip != null) {
            val z = e.raw as ZipArchiveEntry
            if (!zip.canReadEntryData(z)) throw IOException("Unsupported compression or password")
            return zip.getInputStream(z)
        }
        return seven!!.getInputStream(e.raw as SevenZArchiveEntry)
    }

    /** Visits every wanted entry in the fastest order (7z files unpack front to back). */
    fun forEach(wanted: (Entry) -> Boolean, action: (Entry, InputStream) -> Unit) {
        for (e in entries) if (wanted(e)) open(e).use { action(e, it) }
    }

    override fun close() {
        zip?.close(); seven?.close()
    }

    companion object {
        /** Unpacking a .7z holds its dictionary in the app's own memory. Normal 7z settings use 16-64 MB. */
        private val MAX_MEMORY_KB = (Runtime.getRuntime().maxMemory() / 2 / 1024).coerceIn(48L * 1024, 192L * 1024).toInt()
        val EXTENSIONS = setOf("zip", "7z")

        fun isArchive(fileName: String) = !fileName.startsWith(".") && fileName.substringAfterLast('.', "").lowercase() in EXTENSIONS

        fun open(channel: SeekableByteChannel, fileName: String): Archive =
            if (fileName.endsWith(".7z", ignoreCase = true)) {
                Archive(null, SevenZFile(channel, SevenZFileOptions.builder().withMaxMemoryLimitInKb(MAX_MEMORY_KB).build()))
            } else Archive(ZipFile(channel), null)

        private fun clean(name: String) = name.replace('\\', '/').trimStart('/')

        /** True for a name that can't climb out of the folder it is unpacked into. */
        fun isSafe(name: String) = name.isNotBlank() && name.split('/').none { it == ".." } && !name.startsWith("__MACOSX/")
    }
}

/** The game inside an archive. */
class ArchivedGame(val entry: Archive.Entry, val info: DiscInfo) {
    /** Programs write files next to themselves, so they are installed; discs are only unpacked. */
    val isProgram get() = info.container == GameContainer.PBP || info.container == GameContainer.ELF
}

object ArchiveProbe {
    private val DISCS = setOf("iso", "cso", "zso", "chd")
    /** How much of a packed disc is looked at: titles and icons sit near the front. */
    private const val PREFIX = 12 shl 20

    /** Picks the file to start: the biggest disc image, else the outermost program. */
    fun pick(entries: List<Archive.Entry>): Archive.Entry? {
        fun ext(e: Archive.Entry) = e.name.substringAfterLast('.', "").lowercase()
        fun depth(e: Archive.Entry) = e.name.count { it == '/' }
        val ok = entries.filter { Archive.isSafe(it.name) && !it.name.substringAfterLast('/').startsWith(".") }
        return ok.filter { ext(it) in DISCS }.maxByOrNull { it.size }
            ?: ok.filter { it.name.substringAfterLast('/').equals("EBOOT.PBP", true) }.minByOrNull(::depth)
            ?: listOf("pbp", "elf", "prx").firstNotNullOfOrNull { x -> ok.filter { ext(it) == x }.minByOrNull(::depth) }
    }

    /** @return null if there is no playable game inside. */
    fun probe(archive: Archive, prefix: Int = PREFIX): ArchivedGame? {
        val entry = pick(archive.entries) ?: return null
        val head = archive.open(entry).use { input ->
            val buf = ByteArray(minOf(prefix.toLong(), entry.size.coerceAtLeast(0)).toInt())
            var n = 0
            while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
            if (n == buf.size) buf else buf.copyOf(n)
        }
        val reader = PrefixReader(head, entry.size)
        val info = runCatching { DiscProbe.probe(reader) }.getOrNull()
        if (info != null) return ArchivedGame(entry, info)
        // A title further in, or a .chd (needs the whole file): named after the file until it is first played.
        val chd = head.size >= 8 && String(head, 0, 8, Charsets.ISO_8859_1) == "MComprHD"
        if (!chd && !reader.wentPastEnd) return null
        val container = when (entry.name.substringAfterLast('.').lowercase()) {
            "cso" -> GameContainer.CSO; "zso" -> GameContainer.ZSO; "chd" -> GameContainer.CHD
            "iso" -> GameContainer.ISO; else -> return null
        }
        return ArchivedGame(entry, DiscInfo(container, "", "", "", null, homebrew = false))
    }

    private class PrefixReader(private val b: ByteArray, override val size: Long) : DiscReader {
        var wentPastEnd = false
        override fun read(pos: Long, out: ByteArray, len: Int): Int {
            if (pos + len > b.size && pos < size) wentPastEnd = true
            if (pos >= b.size) return 0
            val n = minOf(len.toLong(), b.size - pos).toInt()
            System.arraycopy(b, pos.toInt(), out, 0, n)
            return n
        }
    }
}

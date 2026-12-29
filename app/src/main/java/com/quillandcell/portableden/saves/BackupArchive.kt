package com.quillandcell.portableden.saves

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * One-file backup of everything a player would hate to lose: the games' own
 * saves (PSP/SAVEDATA on the memory stick, files/saves) and save states + thumbnails (files/states/<crc>/...). Written to a
 * place the player picks with the Storage Access Framework (Drive, SD card, PC over USB).
 * Never contains ROMs.
 *
 * Format: a plain .zip with "portableden-backup.txt" (manifest), "saves/...", "states/..." and
 * "config/..." (app settings and on-screen layouts as small text files, see [CONFIG_FILES]).
 */
object BackupArchive {
    const val MANIFEST = "portableden-backup.txt"
    private val ROOTS = listOf("saves", "states", "covers")

    /**
     * What belongs in a backup: the memory stick's SAVEDATA, and states plus thumbnails. Installed
     * homebrew, texture packs and the core's caches are left out. [path] is relative to the root.
     */
    internal fun belongs(root: String, path: String): Boolean = when (root) {
        "saves" -> path.startsWith("PSP/SAVEDATA/") && !path.endsWith(".tmp")
        "states" -> path.endsWith(".state", ignoreCase = true) || path.endsWith(".png", ignoreCase = true)
        "covers" -> '/' !in path && path.endsWith(".jpg", ignoreCase = true) // pictures the player chose
        else -> false
    }

    /** The only config entries written or accepted back (never files on disk: the caller applies them). */
    val CONFIG_FILES = setOf("settings.txt", "touch-landscape.txt", "touch-portrait.txt", "games.json", "library.txt")
    private const val CONFIG_MAX_BYTES = 8 * 1024 * 1024

    /** [config]: config file name -> text, from a restore (empty for backups made before v1.1). */
    data class Summary(val files: Int, val bytes: Long, val config: Map<String, String> = emptyMap())

    /** "key=value" lines; keys and values may not contain line breaks (those pairs are skipped). */
    fun encodeSettings(values: Map<String, String>): String = values.toSortedMap()
        .filter { (k, v) -> '\n' !in k && '\n' !in v && '=' !in k }
        .entries.joinToString("\n") { "${it.key}=${it.value}" }

    fun decodeSettings(text: String): Map<String, String> = text.lines().mapNotNull { line ->
        val i = line.indexOf('=')
        if (i <= 0) null else line.substring(0, i) to line.substring(i + 1)
    }.toMap()

    /** Reads the current entry, or null if it is larger than [max] (InputStream.readNBytes is API 33+). */
    private fun readCapped(input: InputStream, max: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) return out.toByteArray()
            out.write(buf, 0, n)
            if (out.size() > max) return null
        }
    }

    fun write(
        filesDir: File,
        out: OutputStream,
        titles: Map<String, String> = emptyMap(),
        config: Map<String, String> = emptyMap(),
    ): Summary {
        var count = 0
        var bytes = 0L
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            val manifest = buildString {
                appendLine("Portable Den backup v1")
                appendLine("created=${System.currentTimeMillis()}")
                titles.toSortedMap().forEach { (crc, title) -> appendLine("game=$crc|$title") }
            }
            zip.write(manifest.toByteArray())
            zip.closeEntry()
            for ((name, text) in config.toSortedMap()) {
                if (name !in CONFIG_FILES) continue
                zip.putNextEntry(ZipEntry("config/$name"))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            for (root in ROOTS) {
                val base = File(filesDir, root)
                base.walkTopDown().filter { it.isFile && belongs(root, it.relativeTo(base).invariantSeparatorsPath) }.forEach { f ->
                    val rel = root + "/" + f.relativeTo(base).invariantSeparatorsPath
                    zip.putNextEntry(ZipEntry(rel).apply { time = f.lastModified() })
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                    count++
                    bytes += f.length()
                }
            }
        }
        return Summary(count, bytes)
    }

    /**
     * Writes the whole backup to [temp] first and checks it, then copies it to [target] and reads the
     * copy back to make sure every byte arrived. If the copy came out wrong (the cloud folder dropped
     * out halfway), it is written once more from the checked file before giving up with an error.
     */
    fun writeSafely(
        filesDir: File, temp: File, titles: Map<String, String>, config: Map<String, String>,
        target: () -> OutputStream, readBack: () -> InputStream?,
    ): Summary = try {
        temp.parentFile?.mkdirs()
        val summary = temp.outputStream().use { write(filesDir, it, titles, config) }
        val entries = java.util.zip.ZipFile(temp).use { it.size() }
        check(entries >= summary.files + 1) { "the backup came out incomplete" }
        val want = digest(temp.inputStream())
        var ok = false
        for (attempt in 1..2) {
            runCatching { target().use { out -> temp.inputStream().use { it.copyTo(out, 256 * 1024) } } }
            ok = runCatching { readBack()?.let { digest(it) } == want }.getOrDefault(false)
            if (ok) break
        }
        check(ok) { "the backup file couldn't be written completely. Your saves are still safe on this phone" }
        summary
    } finally {
        temp.delete()
    }

    private fun digest(input: InputStream): String = input.use { s ->
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(256 * 1024)
        while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Largest single file, largest total and most entries a restore accepts (save states are tens of MB). */
    private const val MAX_ENTRY_BYTES = 1L shl 30
    private const val MAX_TOTAL_BYTES = 8L shl 30
    private const val MAX_ENTRIES = 200_000

    /** Files that belong together and are replaced as one: a game's save folder, or a state with its picture. */
    private fun groupOf(root: String, rel: String): String = when (root) {
        "saves" -> "saves/" + rel.split('/').take(3).joinToString("/") // saves/PSP/SAVEDATA/<save folder>
        "states" -> "states/" + rel.substringBeforeLast('.')
        else -> "$root/$rel"
    }

    /**
     * Restores a backup into [filesDir]. Only "saves/", "states/" and "covers/" entries are accepted and
     * path traversal ("../") is rejected, so a crafted zip can't write anywhere else.
     *
     * All or nothing: the zip is first copied in whole and opened by its table of contents (a file cut
     * short is refused), every entry is unpacked to a private folder and checked, and only then are files
     * put in place. A game's save folder (or a state and its picture) is replaced as one unit, and if
     * anything fails while putting files in place, every change is undone.
     * [keepNewer]: a save folder or state that already exists and is at least as new as the one in the
     * zip is kept (used when Portable Den brings over Lite's saves).
     */
    fun restore(input: InputStream, filesDir: File, keepNewer: Boolean = false): Summary {
        val canonicalRoot = filesDir.canonicalFile
        val config = mutableMapOf<String, String>()
        val work = File(filesDir, "restore-${System.nanoTime()}").apply { mkdirs() }
        class Staged(val file: File, val target: File, val time: Long, val root: String, val group: String)
        val staged = mutableListOf<Staged>()
        try {
            // 1. The whole file, so a download that stopped early can't pass for a smaller backup.
            val zipFile = File(work, "in.zip")
            zipFile.outputStream().use { out ->
                val buf = ByteArray(256 * 1024); var total = 0L
                input.buffered().use { inp ->
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        total += n
                        require(total <= MAX_TOTAL_BYTES) { "This backup is too large to restore." }
                        out.write(buf, 0, n)
                    }
                }
            }
            // 2. Unpack and check everything; nothing in place yet.
            val zip = try { java.util.zip.ZipFile(zipFile) } catch (e: java.util.zip.ZipException) {
                throw IllegalStateException("This backup file is incomplete or damaged. Nothing was changed.")
            }
            zip.use { z ->
                require(z.getEntry(MANIFEST) != null) { "This file isn't a Portable Den backup." }
                require(z.size() <= MAX_ENTRIES) { "This backup has too many files to restore." }
                var total = 0L
                for (e in z.entries()) {
                    if (e.isDirectory || e.name == MANIFEST) continue
                    if (e.name.startsWith("config/")) {
                        val name = e.name.removePrefix("config/")
                        if (name in CONFIG_FILES) z.getInputStream(e).use { readCapped(it, CONFIG_MAX_BYTES) }?.let { config[name] = String(it) }
                        continue
                    }
                    val target = File(filesDir, e.name).canonicalFile
                    val root = ROOTS.firstOrNull { target.path.startsWith(File(canonicalRoot, it).path + File.separator) } ?: continue
                    val rel = target.relativeTo(File(canonicalRoot, root)).invariantSeparatorsPath
                    if (!belongs(root, rel)) continue
                    val tmp = File(work, "${staged.size}.part")
                    var size = 0L
                    z.getInputStream(e).use { inp ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = inp.read(buf); if (n < 0) break
                                size += n; total += n
                                require(size <= MAX_ENTRY_BYTES && total <= MAX_TOTAL_BYTES) { "This backup is too large to restore." }
                                out.write(buf, 0, n)
                            }
                        }
                    }
                    staged += Staged(tmp, target, e.time, root, groupOf(root, rel))
                }
            }
            zipFile.delete()
            // 3. Put each group in place; on any failure, undo everything.
            val old = File(work, "old").apply { mkdirs() }
            val movedAside = mutableListOf<Pair<File, File>>() // original place -> where it waits
            val placed = mutableListOf<File>()
            var count = 0
            var bytes = 0L
            try {
                for ((group, files) in staged.groupBy { it.group }.toSortedMap()) {
                    val unitDir = if (files.first().root == "saves") File(canonicalRoot, group) else null
                    val existing: List<File> = unitDir?.let { d -> if (d.isDirectory) listOf(d) else emptyList() }
                        ?: files.map { it.target }.filter { it.exists() } +
                            // a state's picture (or the state) already there with the same base name
                            files.first().target.let { t -> t.parentFile?.listFiles { f -> f.nameWithoutExtension == t.nameWithoutExtension && f.isFile }?.toList() ?: emptyList() }
                    val existingUnique = existing.distinct()
                    if (keepNewer && existingUnique.isNotEmpty()) {
                        val theirs = files.maxOf { it.time }
                        val ours = existingUnique.flatMap { f -> if (f.isDirectory) f.walkTopDown().filter { it.isFile }.toList() else listOf(f) }
                            .maxOfOrNull { it.lastModified() } ?: 0L
                        if (theirs <= 0 || ours >= theirs) continue
                    }
                    for (f in existingUnique) {
                        val aside = File(old, "${movedAside.size}")
                        check(f.renameTo(aside)) { "couldn't make room for ${f.name}" }
                        movedAside += f to aside
                    }
                    for (s in files) {
                        s.target.parentFile?.mkdirs()
                        val len = s.file.length()
                        check(s.file.renameTo(s.target)) { "couldn't put ${s.target.name} in place" }
                        placed += s.target
                        if (s.time > 0) s.target.setLastModified(s.time)
                        count++
                        bytes += len
                    }
                }
            } catch (t: Throwable) {
                placed.asReversed().forEach { it.delete() }
                movedAside.asReversed().forEach { (orig, aside) -> orig.parentFile?.mkdirs(); aside.renameTo(orig) }
                throw IllegalStateException("Restoring stopped partway, so nothing was changed (${t.message}).")
            }
            return Summary(count, bytes, config)
        } finally {
            work.deleteRecursively()
        }
    }
}

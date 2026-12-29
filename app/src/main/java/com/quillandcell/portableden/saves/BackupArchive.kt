package com.quillandcell.portableden.saves

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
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
     * Writes the whole backup to [temp] first and checks it, and only then hands it to [target], so a
     * full disk or a closed app can never ruin the backup that is already there.
     */
    fun writeSafely(
        filesDir: File, temp: File, titles: Map<String, String>, config: Map<String, String>, target: () -> OutputStream,
    ): Summary = try {
        temp.parentFile?.mkdirs()
        val summary = temp.outputStream().use { write(filesDir, it, titles, config) }
        val entries = java.util.zip.ZipFile(temp).use { it.size() }
        check(entries >= summary.files + 1) { "the backup came out incomplete" }
        target().use { out -> temp.inputStream().use { it.copyTo(out, 256 * 1024) } }
        summary
    } finally {
        temp.delete()
    }

    /** Largest single file and largest total a restore accepts (save states are tens of MB). */
    private const val MAX_ENTRY_BYTES = 1L shl 30
    private const val MAX_TOTAL_BYTES = 8L shl 30

    /**
     * Restores a backup into [filesDir]. Only "saves/", "states/" and "covers/" entries are accepted and
     * path traversal ("../") is rejected, so a crafted zip can't write anywhere else.
     *
     * Everything is unpacked to a staging folder first and checked; only then are files moved into
     * place, so a broken or truncated zip changes nothing. [keepNewer]: a file that already exists and
     * is at least as new as the one in the zip is kept (used when Portable Den brings over Lite's saves).
     */
    fun restore(input: InputStream, filesDir: File, keepNewer: Boolean = false): Summary {
        val canonicalRoot = filesDir.canonicalFile
        val config = mutableMapOf<String, String>()
        val staging = File(filesDir, "restore-staging").apply { deleteRecursively(); mkdirs() }
        data class Staged(val file: File, val target: File, val time: Long)
        val staged = mutableListOf<Staged>()
        try {
            var total = 0L
            ZipInputStream(input.buffered()).use { zip ->
                // Our backups always start with the manifest: check before touching any file.
                require(zip.nextEntry?.name == MANIFEST) { "This file isn't a Portable Den backup." }
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory) continue
                    // Config is handed back as text, never written to disk; exact names only.
                    if (e.name.startsWith("config/")) {
                        val name = e.name.removePrefix("config/")
                        if (name in CONFIG_FILES) {
                            readCapped(zip, CONFIG_MAX_BYTES)?.let { config[name] = String(it) }
                        }
                        continue
                    }
                    val target = File(filesDir, e.name).canonicalFile
                    // Resolve first, then check: the real location must be inside one of the roots
                    // ("saves/../system/x" resolves to system/ and is skipped), and be a file type we'd
                    // have written ourselves.
                    val root = ROOTS.firstOrNull {
                        target.path.startsWith(File(canonicalRoot, it).path + File.separator)
                    } ?: continue
                    if (!belongs(root, target.relativeTo(File(canonicalRoot, root)).invariantSeparatorsPath)) continue
                    val tmp = File(staging, "${staged.size}.part")
                    var size = 0L
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = zip.read(buf)
                            if (n < 0) break
                            size += n; total += n
                            require(size <= MAX_ENTRY_BYTES && total <= MAX_TOTAL_BYTES) { "This backup is too large to restore." }
                            out.write(buf, 0, n)
                        }
                    }
                    staged += Staged(tmp, target, e.time)
                }
            }
            // The whole zip read cleanly: now put the files in place.
            var count = 0
            var bytes = 0L
            for (s in staged) {
                if (keepNewer && s.target.isFile && s.time > 0 && s.target.lastModified() >= s.time) continue
                s.target.parentFile?.mkdirs()
                val len = s.file.length()
                val moved = s.file.renameTo(s.target) || run {
                    // Different volume or a file in the way: copy, and only then count it.
                    runCatching { s.file.copyTo(s.target, overwrite = true); s.file.delete(); true }.getOrDefault(false)
                }
                if (!moved) continue
                if (s.time > 0) s.target.setLastModified(s.time)
                count++
                bytes += len
            }
            return Summary(count, bytes, config)
        } finally {
            staging.deleteRecursively()
        }
    }
}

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
    internal const val MAX_TOTAL_BYTES = 8L shl 30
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
    /**
     * Restores and start-up recovery take turns across both of the app's processes (the library and
     * the game): a lock file plus a lock for this process. A game starting mid-restore waits here.
     */
    fun <T> exclusive(filesDir: File, block: () -> T): T = synchronized(this) {
        java.io.RandomAccessFile(File(filesDir, "restore.lock"), "rw").use { raf ->
            raf.channel.lock().use { block() }
        }
    }

    /** [beforeStart] runs once the lock is held (e.g. "no game is open"); throw from it to refuse. */
    fun restore(input: InputStream, filesDir: File, keepNewer: Boolean = false, beforeStart: () -> Unit = {}): Summary =
        exclusive(filesDir) { beforeStart(); restoreLocked(input, filesDir, keepNewer) }

    private fun restoreLocked(input: InputStream, filesDir: File, keepNewer: Boolean): Summary {
        val canonicalRoot = filesDir.canonicalFile
        val config = mutableMapOf<String, String>()
        val work = File(filesDir, "restore-${System.nanoTime()}").apply { mkdirs() }
        class Staged(val file: File, val target: File, val time: Long, val root: String, val group: String)
        val staged = mutableListOf<Staged>()
        var keepWork = false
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
                        java.io.FileOutputStream(tmp).use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = inp.read(buf); if (n < 0) break
                                size += n; total += n
                                require(size <= MAX_ENTRY_BYTES && total <= MAX_TOTAL_BYTES) { "This backup is too large to restore." }
                                out.write(buf, 0, n)
                            }
                            out.fd.sync() // on storage before anything that depends on it
                        }
                    }
                    staged += Staged(tmp, target, e.time, root, groupOf(root, rel))
                }
            }
            zipFile.delete()
            // 3. Plan: each save folder is assembled whole in the work folder, then swapped in with two
            //    renames; a state and its picture are swapped file by file.
            class Step(val live: File, val incoming: File?) // incoming null: the live file just goes
            val steps = mutableListOf<Step>()
            var count = 0
            var bytes = 0L
            val newRoot = File(work, "new")
            for ((group, files) in staged.groupBy { it.group }.toSortedMap()) {
                val theirs = files.maxOf { it.time }
                if (files.first().root == "saves") {
                    val live = File(canonicalRoot, group)
                    if (keepNewer && live.exists()) {
                        val ours = live.walkTopDown().filter { it.isFile }.maxOfOrNull { it.lastModified() } ?: 0L
                        if (theirs <= 0 || ours >= theirs) continue
                    }
                    val whole = File(newRoot, "${steps.size}")
                    for (f in files) {
                        val dest = File(whole, f.target.relativeTo(live).path)
                        dest.parentFile?.mkdirs()
                        check(f.file.renameTo(dest)) { "couldn't prepare ${f.target.name}" }
                        if (f.time > 0) dest.setLastModified(f.time)
                        count++; bytes += dest.length()
                    }
                    steps += Step(live, whole)
                } else {
                    val t = files.first().target
                    val isState = { f: File -> f.name.endsWith(".state", ignoreCase = true) }
                    val incomingState = files.firstOrNull { isState(it.target) }
                    val same = t.parentFile?.listFiles { x -> x.isFile && x.nameWithoutExtension == t.nameWithoutExtension }?.toList().orEmpty()
                    if (keepNewer) {
                        // States compare with states, pictures with pictures; a leftover picture never
                        // keeps out a state the player doesn't have.
                        val theirsT = incomingState?.time ?: theirs
                        val oursT = if (incomingState != null) same.firstOrNull(isState)?.lastModified()
                            else same.firstOrNull { !isState(it) }?.lastModified()
                        if (oursT != null && (theirsT <= 0 || oursT >= theirsT)) continue
                    }
                    for (f in files) {
                        if (f.time > 0) f.file.setLastModified(f.time)
                        count++; bytes += f.file.length()
                        steps += Step(f.target, f.file)
                    }
                    // A state and its picture are one unit only when a state is coming: then a leftover
                    // picture of the old state goes. A picture alone never removes anything.
                    if (incomingState != null) same.filter { x -> files.none { it.target == x } }.forEach { steps += Step(it, null) }
                }
            }
            // 4. Commit. Every step is written to a checksummed journal record (flushed to disk) before it
            //    happens. From the first change on, the work folder (which holds the originals) is kept
            //    until the restore is known to be committed or fully undone, here or at the next start.
            val journal = File(work, JOURNAL)
            val old = File(work, "old").apply { mkdirs() }
            keepWork = true
            // The work folder itself must be findable after a power cut before any original moves into it.
            check(syncDir(old) && syncDir(work) && syncDir(work.parentFile!!)) { "couldn't prepare the restore" }
            try {
                steps.forEachIndexed { i, st ->
                    val aside = if (st.live.exists()) File(old, "$i") else null
                    record(journal, "STEP", enc(st.live.path), aside?.path?.let(::enc) ?: "-")
                    if (aside != null) check(st.live.renameTo(aside)) { "couldn't make room for ${st.live.name}" }
                    st.incoming?.let { inc ->
                        st.live.parentFile?.mkdirs()
                        check(inc.renameTo(st.live)) { "couldn't put ${st.live.name} in place" }
                    }
                }
                // The new files and every folder entry reach storage before the restore is called done.
                val synced = steps.all { st -> st.live.parentFile?.let { syncDir(it) } != false && (!st.live.isDirectory || syncTree(st.live)) } &&
                    syncDir(old) && syncDir(work)
                check(synced) { "couldn't save the restored files to storage" }
            } catch (t: Throwable) {
                if (rollBack(work, canonicalRoot)) { keepWork = false; throw IllegalStateException("Restoring stopped partway, so nothing was changed (${t.message}).") }
                keep(work); keepWork = true
                throw IllegalStateException(KEPT_MESSAGE)
            }
            // Committed once this record is on disk. If writing it fails, the restore is undone instead.
            val committed = runCatching { record(journal, DONE) }.isSuccess
            if (!committed) {
                if (rollBack(work, canonicalRoot)) { keepWork = false; throw IllegalStateException("Restoring couldn't finish, so nothing was changed.") }
                keep(work); keepWork = true
                throw IllegalStateException(KEPT_MESSAGE)
            }
            keepWork = false
            return Summary(count, bytes, config)
        } finally {
            if (!keepWork) work.deleteRecursively()
        }
    }

    internal const val JOURNAL = "journal.txt"
    internal const val DONE = "DONE"
    const val KEPT_MESSAGE = "Restoring stopped partway and couldn't be fully undone. Your earlier saves are kept safe " +
        "inside Portable Den; contact support@quillandcell.com and we'll help you get them back."
    private const val ROLLBACK = "ROLLBACK"

    /** Paths go into the journal encoded, so no file name can break a record apart. */
    internal fun enc(path: String): String = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(path.toByteArray())
    internal fun dec(field: String): String? = runCatching { String(java.util.Base64.getUrlDecoder().decode(field)) }.getOrNull()

    private fun crc(text: String) = java.util.zip.CRC32().apply { update(text.toByteArray()) }.value.toString(16)

    /** One journal record: fields, then a checksum of them, then a line break; flushed to storage. */
    internal fun record(journal: File, vararg fields: String) {
        require(fields.none { '\t' in it || '\n' in it }) { "bad journal field" }
        val body = fields.joinToString("\t")
        // A line left half-written by a crash must not swallow this record: start on a fresh line.
        val lead = if (journal.length() > 0 && java.io.RandomAccessFile(journal, "r").use { f -> f.seek(f.length() - 1); f.read() } != '\n'.code) "\n" else ""
        java.io.FileOutputStream(journal, true).use { it.write("$lead$body\t${crc(body)}\n".toByteArray()); it.fd.sync() }
        journal.parentFile?.let { check(syncDir(it)) { "couldn't save the restore log" } }
    }

    /** Complete, intact records only: a line cut short by a crash (no checksum match) never counts. */
    private fun records(journal: File): List<List<String>> {
        if (!journal.exists()) return emptyList()
        val text = journal.readText()
        val lines = text.split('\n').let { if (text.endsWith("\n")) it.dropLast(1) else it.dropLast(1) } // last piece without \n is partial
        // Only the last, unfinished piece (no line end) may be a crash leftover. A complete line that
        // doesn't check out means the log can't be trusted: the caller keeps everything instead.
        return lines.filter { it.isNotEmpty() }.map { line ->
            val parts = line.split('\t')
            check(parts.size >= 2) { "damaged restore log" }
            val body = parts.dropLast(1).joinToString("\t")
            check(crc(body) == parts.last()) { "damaged restore log" }
            parts.dropLast(1)
        }
    }

    /**
     * Makes a folder's entries (renames, new files) durable. False if that failed on the phone; on a
     * desktop JVM (unit tests) there is no android.system.Os and this is skipped.
     */
    private fun syncDir(dir: File): Boolean {
        if (System.getProperty("java.vm.name") != "Dalvik") return true // desktop unit tests: no android.system.Os
        return try {
            val fd = android.system.Os.open(dir.path, android.system.OsConstants.O_RDONLY, 0)
            try { android.system.Os.fsync(fd) } finally { android.system.Os.close(fd) }
            true
        } catch (e: Exception) { false }
    }

    /** Every folder in [tree] (deepest first) and the folder holding it. */
    private fun syncTree(tree: File): Boolean {
        var ok = true
        if (tree.isDirectory) tree.walkBottomUp().filter { it.isDirectory }.forEach { if (!syncDir(it)) ok = false }
        tree.parentFile?.let { if (!syncDir(it)) ok = false }
        return ok
    }

    /**
     * Undoes the restore in [work], newest step first: each original goes back from where it was put
     * aside, and anything new in its place is removed. A ROLLBACK record is written first, so a crash
     * halfway through is simply finished at the next start. Only paths inside the app's own save
     * folders and this restore's own work folder are ever touched. True if everything went back.
     */
    private fun rollBack(work: File, root: File): Boolean = runCatching {
        val journal = File(work, JOURNAL)
        val recs = records(journal)
        val oldEntries = File(work, "old").listFiles()?.map { it.canonicalPath }.orEmpty()
        if (recs.none { it[0] == "STEP" }) return@runCatching oldEntries.isEmpty() // an original nobody accounts for: keep
        // Every record must make sense before anything is touched; otherwise leave it all alone.
        val steps = recs.filter { it[0] == "STEP" }.map { r ->
            check(r.size == 3) { "unreadable restore log" }
            val live = File(dec(r[1]) ?: error("unreadable restore log"))
            val aside = if (r[2] == "-") null else File(dec(r[2]) ?: error("unreadable restore log"))
            live to aside
        }
        // Every original in old/ must belong to a step; otherwise keep it all rather than lose one.
        if (!oldEntries.all { e -> steps.any { it.second?.canonicalPath == e } }) return@runCatching false
        // At start-up: a save written after this restore began (the player kept playing after an undo
        // that couldn't finish) is never overwritten. Such a restore is kept for the player instead.
        if (recs.lastOrNull()?.get(0) != ROLLBACK) record(journal, ROLLBACK)
        val oldDir = File(work, "old").canonicalPath + File.separator
        val allowed = ROOTS.map { File(root, it).canonicalPath + File.separator }
        var ok = true
        for ((live, aside) in steps.asReversed()) {
            if (allowed.none { live.canonicalPath.startsWith(it) }) { ok = false; continue }
            if (aside == null) {
                if (live.exists() && !live.deleteRecursively()) ok = false
                else if (live.parentFile?.let { syncDir(it) } == false) ok = false
                continue
            }
            if (!aside.canonicalPath.startsWith(oldDir)) { ok = false; continue }
            if (!aside.exists()) {
                // Never started, or already moved back before an interruption: make sure that is durable.
                if (live.parentFile?.let { syncDir(it) } == false || !syncDir(aside.parentFile ?: work)) ok = false
                continue
            }
            if (live.exists() && !live.deleteRecursively()) { ok = false; continue }
            live.parentFile?.mkdirs()
            if (!aside.renameTo(live)) ok = false
            else if (live.parentFile?.let { syncDir(it) } == false || !syncDir(aside.parentFile!!)) ok = false
        }
        ok
    }.getOrDefault(false)

    /**
     * An undo that couldn't finish is never retried later (a retry could overwrite saves made since):
     * its folder, with every original still in it, is renamed "kept-..." and left for the player.
     */
    private fun keep(work: File) {
        // Marked first, so even if the rename below fails it is never replayed (see [recover]).
        runCatching { record(File(work, JOURNAL), ABANDON) }
        val kept = File(work.parentFile, "kept-" + work.name.removePrefix("restore-"))
        if (work.renameTo(kept)) syncDir(work.parentFile!!)
    }

    private const val ABANDON = "ABANDON"

    /** Folders of originals from restores that couldn't be undone; shown in Settings (Saves). */
    fun keptFolders(filesDir: File): List<File> = filesDir.listFiles { f -> f.isDirectory && f.name.startsWith("kept-") }?.toList().orEmpty()

    /**
     * Call once when the app starts: finishes the clean-up of any restore that was interrupted (the
     * app closed or the phone turned off halfway), putting the player's original saves back.
     */
    fun recover(filesDir: File) = exclusive(filesDir) {
        filesDir.listFiles { f -> f.isDirectory && f.name.startsWith("restore-") }?.forEach { work ->
            val recs = runCatching { records(File(work, JOURNAL)) }.getOrNull()
            if (recs?.lastOrNull()?.get(0) == DONE) { work.deleteRecursively(); return@forEach } // committed
            if (putBackOnlyIntoEmptyPlaces(work, filesDir.canonicalFile, recs)) work.deleteRecursively() else keep(work)
        }
    }

    /**
     * Start-up recovery never deletes or overwrites anything: by now the player may have saved again,
     * and nothing can tell a restored file from a new save for certain. An original goes back only
     * where its place is empty; everything else stays as it is, and originals that couldn't go back
     * stay in the kept folder. True if nothing was left over (every original is back in place).
     */
    private fun putBackOnlyIntoEmptyPlaces(work: File, root: File, recs: List<List<String>>?): Boolean {
        val old = File(work, "old")
        val leftovers = { old.listFiles()?.isNotEmpty() == true }
        if (recs == null) return !leftovers() // unreadable log: touch nothing
        val allowed = ROOTS.map { File(root, it).canonicalPath + File.separator }
        val oldDir = old.canonicalPath + File.separator
        for (r in recs.filter { it[0] == "STEP" && it.size == 3 && it[2] != "-" }.asReversed()) {
            val live = dec(r[1])?.let(::File) ?: continue
            val aside = dec(r[2])?.let(::File) ?: continue
            if (allowed.none { live.canonicalPath.startsWith(it) } || !aside.canonicalPath.startsWith(oldDir)) continue
            if (!aside.exists() || live.exists()) continue
            live.parentFile?.mkdirs()
            if (aside.renameTo(live)) { live.parentFile?.let { syncDir(it) }; syncDir(old) }
        }
        return !leftovers()
    }
}

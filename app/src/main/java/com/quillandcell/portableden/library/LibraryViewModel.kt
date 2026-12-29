package com.quillandcell.portableden.library

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quillandcell.portableden.PortableDenApp
import com.quillandcell.portableden.data.Game
import com.quillandcell.portableden.data.GamePrefs
import com.quillandcell.portableden.data.GameSettings
import com.quillandcell.portableden.data.GameWithSettings
import com.quillandcell.portableden.data.LibraryFolder
import com.quillandcell.portableden.data.Cheat
import com.quillandcell.portableden.art.CoverStore
import com.quillandcell.portableden.data.LibraryViewMode
import com.quillandcell.portableden.data.SortOrder
import com.quillandcell.portableden.disc.Archive
import com.quillandcell.portableden.disc.ArchiveStore
import com.quillandcell.portableden.disc.GameFiles
import com.quillandcell.portableden.emu.CheatCodes
import com.quillandcell.portableden.emu.CoreSettings
import com.quillandcell.portableden.emu.GraphicsPreset
import com.quillandcell.portableden.saves.SaveData
import com.quillandcell.portableden.data.AppSettings
import com.quillandcell.portableden.data.ProfileRepository
import com.quillandcell.portableden.input.TouchLayout
import com.quillandcell.portableden.emu.TexturePacks
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import com.quillandcell.portableden.saves.BackupArchive
import com.quillandcell.portableden.saves.BackupContent
import com.quillandcell.portableden.edition.Edition
import com.quillandcell.portableden.saves.GameExtras
import kotlinx.coroutines.Dispatchers
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class LibraryFilters(val query: String = "", val sort: SortOrder = SortOrder.TITLE, val favoritesOnly: Boolean = false)

/** [covers] = pictures done to total while box art downloads. */
data class LibraryStatus(val scanning: ScanProgress? = null, val message: String? = null, val covers: Pair<Int, Int>? = null)

/** Settings → Texture packs. [importing] = "name · n files" while a copy runs. */
data class TextureState(val packs: List<TexturePacks.Pack> = emptyList(), val importing: String? = null)

data class LibraryUiState(
    val games: List<GameWithSettings> = emptyList(),
    val recent: List<GameWithSettings> = emptyList(),
    val folders: List<LibraryFolder> = emptyList(),
    val totalGames: Int = 0,
    val filters: LibraryFilters = LibraryFilters(),
    val status: LibraryStatus = LibraryStatus(),
    val loaded: Boolean = false,
)

/** Library screen state: Room is the single source of truth; scans write to it. */
/** One backup or restore at a time in this process, whichever screen started it. */
private val sharedBackupLock = Mutex()

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val db = (app as PortableDenApp).database
    private val resolver = app.contentResolver
    private val archives = ArchiveStore(app)
    private val scanner = LibraryScanner(resolver, db, app.filesDir, archives)
    private val scanLock = Mutex()
    private val covers = CoverStore(app)
    private val coverLock = Mutex()
    private val backupLock = sharedBackupLock

    private val files: File = app.filesDir
    private val settings = AppSettings(app)
    private val profiles = ProfileRepository(db)
    private val extras = GameExtras(db, app.filesDir)

    /** Settings → Texture packs. */
    val textures = MutableStateFlow(TextureState())

    private val filters = MutableStateFlow(LibraryFilters(sort = settings.librarySort))
    private val status = MutableStateFlow(LibraryStatus())

    val state: StateFlow<LibraryUiState> = combine(
        db.games().observeLibrary(),
        db.games().observeRecent(12),
        db.folders().observeAll(),
        filters,
        status,
    ) { all, recent, folders, f, st ->
        val q = f.query.trim()
        val filtered = all.asSequence()
            .filter { !f.favoritesOnly || it.game.isFavorite }
            .filter {
                q.isEmpty() || it.game.displayTitle.contains(q, true) || it.game.headerTitle.contains(q, true) ||
                    it.game.fileName.contains(q, true)
            }
            .let { seq ->
                when (f.sort) {
                    SortOrder.TITLE -> seq.sortedBy { it.game.displayTitle.lowercase() }
                    SortOrder.RECENT -> seq.sortedByDescending { it.game.lastPlayedAt ?: 0L }
                    SortOrder.MOST -> seq.sortedByDescending { it.game.playTimeSeconds }
                    SortOrder.ADDED -> seq.sortedByDescending { it.game.addedAt }
                }
            }.toList()
        LibraryUiState(filtered, recent, folders, all.size, f, st, loaded = true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    init {
        viewModelScope.launch(Dispatchers.IO) { settings.dropUrisWithoutPermission(resolver) } // restores cut short are undone in PortableDenApp.onCreate
        // Pick up new/removed files every time the library opens (unchanged files are skipped).
        rescanAll(quiet = true)
    }

    fun setQuery(q: String) = filters.update { it.copy(query = q) }
    fun setSort(s: SortOrder) { settings.librarySort = s; filters.update { it.copy(sort = s) } }
    fun toggleFavoritesOnly() = filters.update { it.copy(favoritesOnly = !it.favoritesOnly) }
    fun consumeMessage() = status.update { it.copy(message = null) }
    fun showMessage(msg: String) = status.update { it.copy(message = msg) }

    fun addFolder(treeUri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val name = treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')?.ifBlank { null } ?: "Games"
        val id = db.folders().insert(LibraryFolder(treeUri = treeUri.toString(), displayName = name, addedAt = System.currentTimeMillis()))
        val folder = if (id > 0) LibraryFolder(id, treeUri.toString(), name, System.currentTimeMillis())
        else db.folders().observeAllOnce().firstOrNull { it.treeUri == treeUri.toString() }
        settings.coversPaused = false
        folder?.let { scanFolders(listOf(it), quiet = false) }
    }

    fun rescanAll(quiet: Boolean = false) = viewModelScope.launch(Dispatchers.IO) {
        scanFolders(db.folders().observeAllOnce(), quiet)
    }

    private suspend fun scanFolders(folders: List<LibraryFolder>, quiet: Boolean) = scanLock.withLock {
        var added = 0; var missing = 0; var failed = 0; var damaged = 0
        for (folder in folders) {
            val result = runCatching {
                scanner.scan(folder) { p -> status.update { it.copy(scanning = p) } }
            }.getOrNull()
            if (result == null) failed++ else { added += result.added; missing += result.missing; damaged += result.damaged }
        }
        val msg = when {
            failed > 0 -> "Couldn't read $failed folder(s). Remove and add them again to re-grant access."
            quiet && added == 0 && missing == 0 -> null
            else -> buildString {
                append(if (added == 0) "No new games" else "Added $added game${if (added == 1) "" else "s"}")
                if (missing > 0) append(" · $missing no longer found")
                if (damaged > 0) append(" · $damaged file${if (damaged == 1) "" else "s"} can't be read: copy ${if (damaged == 1) "it" else "them"} again")
            }
        }
        status.update { it.copy(scanning = null, message = msg ?: it.message) }
        runCatching { extras.applyWaiting() }
        matchCovers()
        downloadCovers()
    }

    // ------------------------------------------------------------------ covers
    /** Player's cover folder: matched to games by file name (custom covers still win). */
    fun setCoverFolder(treeUri: Uri?) = viewModelScope.launch(Dispatchers.IO) {
        settings.coverFolderUri?.let { old ->
            runCatching { resolver.releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        if (treeUri != null) runCatching { resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        settings.coverFolderUri = treeUri?.toString()
        val n = matchCovers()
        status.update { it.copy(message = if (treeUri == null) "Cover folder removed" else "Found covers for $n game${if (n == 1) "" else "s"}") }
    }

    /** null = the one-time question hasn't been answered yet. */
    private val _coverDownload = MutableStateFlow(settings.coverDownload)
    val coverDownload: StateFlow<Boolean?> = _coverDownload

    fun setCoverDownload(on: Boolean) {
        settings.coverDownload = on
        _coverDownload.value = on
        if (on) { settings.coversPaused = false; viewModelScope.launch(Dispatchers.IO) { downloadCovers() } }
    }

    /**
     * Finds each game's pictures. Grid and list: the icon inside the game, else a picture named like it (in the
     * cover folder or next to the games, also works with ES-DE's downloaded_media/psp/covers), else box art.
     * Box art view: the named picture, else box art. A cover the player set always wins.
     * @return games with a picture of the player's own.
     */
    private suspend fun matchCovers(): Int {
        val trees = listOfNotNull(settings.coverFolderUri) + db.folders().observeAllOnce().map { it.treeUri }
        val images = trees.flatMap { t ->
            runCatching { SafTree.files(resolver, Uri.parse(t)).filter { CoverMatcher.isImage(it.name) }.toList() }.getOrDefault(emptyList())
        }.map { it.name to it.uri.toString() }
        val games = db.games().observeLibraryOnce()
        val own = CoverMatcher.match(games.map { CoverMatcher.GameKey(it.id, it.fileName, it.displayTitle) }, images)
        for (g in games) {
            val icon = GameFiles.iconFile(files, g.saveKey).takeIf { it.isFile }?.let { Uri.fromFile(it).toString() }
            val box = own[g.id] ?: covers.match(g)?.let { covers.cached(it) }?.toString()
            val auto = icon ?: box
            if (g.autoArtUri != auto || g.boxArtUri != box) db.games().setFoundArt(g.id, auto, box)
        }
        return own.size
    }

    /** Fetches missing box art, a few at a time, if the player said yes and the connection suits. */
    private suspend fun downloadCovers(asked: Boolean = false) {
        if (settings.coverDownload != true || settings.coversPaused) return
        if (coverLock.isLocked) return
        coverLock.withLock {
            val todo = db.games().observeLibraryOnce().filter { !it.missing && it.boxArtUri == null }
                .mapNotNull { g -> covers.match(g)?.let { g to it } }.groupBy({ it.second }, { it.first }).toList()
            if (todo.isEmpty()) { if (asked) say("Covers are up to date"); return }
            if (settings.coverWifiOnly && !covers.onUnmeteredNetwork()) { if (asked) say("Covers will download on Wi-Fi. You can change this in Settings."); return }
            val done = AtomicInteger(); val got = AtomicInteger(); val offline = AtomicInteger()
            status.update { it.copy(covers = 0 to todo.size) }
            val next = AtomicInteger()
            coroutineScope {
                repeat(3) {
                    launch(Dispatchers.IO) {
                        while (offline.get() < 3) { // no connection: stop, and try again next time
                            ensureActive()
                            val (name, games) = todo.getOrNull(next.getAndIncrement()) ?: break
                            if (settings.coverDownload != true || settings.coversPaused) break
                            if (settings.coverWifiOnly && !covers.onUnmeteredNetwork()) break // Wi-Fi dropped: the rest waits
                            runCatching { covers.download(name).toString() }
                                .onSuccess { uri ->
                                    got.incrementAndGet()
                                    games.forEach { g -> db.games().get(g.id)?.let { db.games().setFoundArt(it.id, it.autoArtUri ?: uri, uri) } }
                                }
                                .onFailure { if (it.message?.startsWith("HTTP 4") != true) offline.incrementAndGet() }
                            status.update { it.copy(covers = done.incrementAndGet() to todo.size) }
                        }
                    }
                }
            }
            status.update { it.copy(covers = null) }
            when {
                got.get() > 0 -> say("Added box art for ${got.get()} game${if (got.get() == 1) "" else "s"}" + if (settings.libraryView != LibraryViewMode.TALL) ". See it with View → Box art." else "")
                asked -> say("Couldn't reach the cover server. Check your connection and try again.")
            }
        }
    }

    private fun say(text: String) = status.update { it.copy(message = text) }

    /** "Refresh covers": look again for the player's own pictures and fetch what's missing. */
    fun refreshCovers() = viewModelScope.launch(Dispatchers.IO) {
        settings.coversPaused = false
        matchCovers()
        if (settings.coverDownload == true) downloadCovers(asked = true) else say("Covers refreshed. Turn on Download cover art in Settings to fetch box art.")
    }

    fun coverCacheBytes(): Long = covers.cacheBytes()

    fun clearCoverCache() = viewModelScope.launch(Dispatchers.IO) {
        settings.coversPaused = true
        coverLock.withLock { covers.clearCache(); matchCovers() }
        say("Cover cache cleared. Refresh covers downloads them again.")
    }

    /** "Find cover…": names in the box art list, and using one of them for this game. */
    suspend fun searchCovers(query: String): List<String> = withContext(Dispatchers.IO) { covers.index.search(query) }

    fun useBoxArt(game: Game, name: String) = viewModelScope.launch(Dispatchers.IO) {
        say(runCatching { covers.download(name) }.fold(
            { uri -> covers.keep(game, uri)?.let { covers.forget(game); db.games().setCustomArt(game.id, it.toString()); "New cover for ${game.displayTitle}" } ?: "Portable Den couldn't read that picture" },
            { "Couldn't download that picture. Check your connection and try again." }))
    }

    // ------------------------------------------------------------------ automatic backup
    /**
     * The folder the automatic backup goes to (e.g. in Google Drive), or null = off. Two files are kept
     * there and the older one is rewritten each time, so a good backup is always left untouched.
     */
    fun setAutoBackupFile(uri: Uri?) = viewModelScope.launch(Dispatchers.IO) {
        // Never while a backup is being written (it could record its file against the new folder).
        val on = backupLock.withLock {
            settings.autoBackupUri?.let { old ->
                runCatching {
                    resolver.releasePersistableUriPermission(Uri.parse(old),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
            }
            if (uri != null) {
                runCatching {
                    resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
            }
            // Only switched on if Android really kept the access (otherwise it would fail later, silently).
            val kept = uri != null && resolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
            settings.autoBackupUri = if (kept) uri.toString() else null
            settings.lastAutoBackupAt = 0L
            kept
        }
        when {
            on -> autoBackupIfDue(force = true)
            uri != null -> status.update { it.copy(message = "Portable Den couldn't keep access to that folder. Try another folder.") }
            else -> status.update { it.copy(message = "Automatic backup is off") }
        }
    }

    /** Called when the library comes back after a game: writes the backup if saves changed. */
    fun autoBackupIfDue(force: Boolean = false) = viewModelScope.launch(Dispatchers.IO) {
        val target = settings.autoBackupUri ?: return@launch
        if (!android.provider.DocumentsContract.isTreeUri(Uri.parse(target))) {
            // Set up before 1.2.2 as a single file, which a failed write could spoil: ask for a folder.
            settings.autoBackupUri = null
            status.update { it.copy(message = "Automatic backup now keeps two copies in a folder. Choose a folder in Settings to turn it back on.") }
            return@launch
        }
        val newest = listOf("saves/PSP/SAVEDATA", "states").flatMap { File(files, it).walkTopDown().filter { f -> f.isFile }.toList() }
            .maxOfOrNull { it.lastModified() } ?: 0L
        if (!force && newest <= settings.lastAutoBackupAt) return@launch
        if (backupLock.isLocked && !force) return@launch
        val startedAt = System.currentTimeMillis()
        val ok = runCatching { writeAutoBackup(Uri.parse(target)) }.isSuccess
        if (ok) settings.lastAutoBackupAt = startedAt
        else status.update { it.copy(message = "Automatic backup failed. Check your free space, or choose the backup file again in Settings.") }
        if (ok && force) status.update { it.copy(message = "Automatic backup is on") }
    }

    // ------------------------------------------------------------------ texture packs
    fun refreshTextures() = viewModelScope.launch(Dispatchers.IO) {
        textures.update { it.copy(packs = TexturePacks.list(files)) }
    }

    /** Copies a pack folder into Portable Den. [discId]: the game to use it for when the pack doesn't say. */
    fun importTextureFolder(treeUri: Uri, discId: String? = null) = viewModelScope.launch(Dispatchers.IO) {
        val root = TexturePacks.staging(files)
        val packName = SafTree.displayName(resolver, treeUri)
        var count = 0
        val ok = runCatching {
            SafTree.files(resolver, treeUri, maxDepth = 8).forEach { e ->
                val inPack = if (discId == null) "$packName/${e.relativePath}" else e.relativePath
                val target = TexturePacks.placeIn(inPack, discId)?.let { TexturePacks.targetFor(root, it) } ?: return@forEach
                target.parentFile?.mkdirs()
                resolver.openInputStream(e.uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
                if (++count % 25 == 0) textures.update { it.copy(importing = "$packName · $count files") }
            }
        }.isSuccess && count > 0
        finishImport(packName, count, TexturePacks.finish(files, root, ok))
    }

    /** A pack as one .zip or .7z (folders inside are kept). */
    fun importTextureFile(uri: Uri, discId: String? = null) = viewModelScope.launch(Dispatchers.IO) {
        val root = TexturePacks.staging(files)
        val name = GameFiles.displayName(resolver, uri) ?: "pack.zip"
        var count = 0
        val ok = runCatching {
            archives.read(uri, name) { a ->
                a.forEach({ Archive.isSafe(it.name) }) { e, input ->
                    val target = TexturePacks.placeIn(e.name, discId)?.let { TexturePacks.targetFor(root, it) } ?: return@forEach
                    target.parentFile?.mkdirs()
                    target.outputStream().use { input.copyTo(it) }
                    if (++count % 25 == 0) textures.update { it.copy(importing = "$name · $count files") }
                }
            }
        }.isSuccess && count > 0
        finishImport(name, count, TexturePacks.finish(files, root, ok))
    }

    private fun finishImport(name: String, count: Int, ok: Boolean) {
        textures.update { TextureState(packs = TexturePacks.list(files), importing = null) }
        status.update {
            it.copy(message = if (ok) "Imported $name ($count file${if (count == 1) "" else "s"}). Restart a game to use it."
            else "Couldn't import $name. A pack needs its game's disc ID in a folder name; otherwise import it from that game's details.")
        }
    }

    fun deleteTexturePack(name: String) = viewModelScope.launch(Dispatchers.IO) {
        TexturePacks.delete(files, name)
        textures.update { it.copy(packs = TexturePacks.list(files)) }
    }

    // ------------------------------------------------------------------ game saves (console format)
    private fun plural(n: Int, one: String) = "$n $one${if (n == 1) "" else "s"}"

    /** Saves from a memory stick or another emulator: a .zip or .7z, or the SAVEDATA folder itself. */
    fun importSaves(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val saves = mutableSetOf<String>()
        runCatching { BackupArchive.exclusive(files) { // never at the same time as a restore
            archives.read(uri, GameFiles.displayName(resolver, uri) ?: "saves.zip") { a ->
                a.forEach({ Archive.isSafe(it.name) && SaveData.relativePath(it.name) != null }) { e, input ->
                    val rel = SaveData.relativePath(e.name)!!
                    SaveData.write(files, rel, input)
                    saves += rel.substringBefore('/')
                }
            }
        } }
        val n = saves.size
        status.update { it.copy(message = if (n > 0) "Imported ${plural(n, "save")}" else "No game saves found in that file") }
    }

    fun importSavesFolder(tree: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val folders = mutableSetOf<String>()
        val name = SafTree.displayName(resolver, tree)
        runCatching { BackupArchive.exclusive(files) { // never at the same time as a restore
            SafTree.files(resolver, tree, maxDepth = 4).forEach { e ->
                val rel = SaveData.relativePath("$name/${e.relativePath}") ?: return@forEach
                resolver.openInputStream(e.uri)?.use { SaveData.write(files, rel, it) }
                folders += rel.substringBefore('/')
            } }
        }
        status.update { it.copy(message = if (folders.isNotEmpty()) "Imported ${plural(folders.size, "save")}" else "No game saves found in that folder") }
    }

    fun exportSaves(target: Uri, game: Game? = null) = viewModelScope.launch(Dispatchers.IO) {
        val n = runCatching {
            resolver.openOutputStream(target, "wt")?.use { SaveData.exportZip(it, files, game?.gameCode?.ifBlank { null }) } ?: -1
        }.getOrDefault(-1)
        status.update { it.copy(message = when { n < 0 -> "Couldn't write that file"; n == 0 -> "This game has no saves yet"; else -> "Exported ${plural(n, "save")}" }) }
    }

    // ------------------------------------------------------------------ cheats
    /** Adds a game's cheats from a cheat file, all switched off. */
    fun importCheats(game: Game, uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val found = runCatching {
            resolver.openInputStream(uri)?.bufferedReader()?.useLines { CheatCodes.fromFile(it, game.gameCode) }
        }.getOrNull().orEmpty()
        val have = db.cheats().forGame(game.id).map { it.code }.toSet()
        val new = found.filter { it.code !in have }
        new.forEach { db.cheats().upsert(Cheat(gameId = game.id, name = it.name, code = it.code, enabled = false)) }
        status.update { it.copy(message = when {
            found.isEmpty() -> "That file has no cheats for ${game.displayTitle}"
            new.isEmpty() -> "You already have all the cheats in that file"
            else -> "Added ${plural(new.size, "cheat")}. Turn them on in the game's pause menu."
        }) }
    }

    /** Homebrew installed from a .zip: deletes its files. Its saves and states stay. */
    fun uninstall(game: Game) = viewModelScope.launch(Dispatchers.IO) {
        val f = Uri.parse(game.documentUri).takeIf { it.scheme == "file" }?.path?.let { File(it) } ?: return@launch
        val base = GameFiles.installedDir(files).canonicalPath + File.separator
        var dir = f.canonicalFile
        if (!dir.path.startsWith(base)) return@launch
        while (dir.parentFile != null && dir.parentFile!!.canonicalPath + File.separator != base) dir = dir.parentFile!!
        dir.deleteRecursively()
        db.games().delete(game.id)
        status.update { it.copy(message = "${game.displayTitle} removed") }
    }

    /** Settings → Storage: space used by games unpacked from .zip and .7z files. */
    val unpackedBytes = MutableStateFlow(0L)
    fun refreshUnpacked() = viewModelScope.launch(Dispatchers.IO) { unpackedBytes.value = archives.usedBytes() }
    fun clearUnpacked() = viewModelScope.launch(Dispatchers.IO) { archives.clear(); unpackedBytes.value = archives.usedBytes() }

    fun removeFolder(folder: LibraryFolder) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            resolver.releasePersistableUriPermission(Uri.parse(folder.treeUri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        db.folders().delete(folder) // cascades to its games, settings and save-state rows
    }

    /** "Open a single file": record it (no folder) and hand back its id for launching. */
    fun openSingleFile(uri: Uri, onReady: (Long) -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        when (val r = GameImporter(getApplication(), db).import(uri, preferLibraryCopy = false)) {
            is GameImporter.Result.Ok -> { runCatching { extras.applyWaiting() }; withContext(Dispatchers.Main) { onReady(r.gameId) } }
            is GameImporter.Result.NotAGame ->
                status.update { it.copy(message = "${r.name} isn't a game Portable Den can play (.iso, .cso, .zso, .chd, .pbp, .elf or .prx, also inside a .zip or .7z)") }
            is GameImporter.Result.Unreadable ->
                status.update { it.copy(message = "Portable Den isn't allowed to read ${r.name}. Pick it again.") }
        }
    }

    fun toggleFavorite(game: Game) = viewModelScope.launch(Dispatchers.IO) {
        db.games().setFavorite(game.id, !game.isFavorite)
    }

    fun rename(game: Game, title: String) = viewModelScope.launch(Dispatchers.IO) {
        title.trim().takeIf { it.isNotEmpty() }?.let { db.games().rename(game.id, it) }
    }

    /** Settings and on-screen layouts that travel in a backup (see BackupArchive.CONFIG_FILES). */
    private val backupContent = BackupContent(app)
    private suspend fun backupConfig(): Map<String, String> = backupContent.config()

    /** @return true if the backup carried any config (backups made before v1.1 don't). */
    private suspend fun applyBackupConfig(config: Map<String, String>, fillOnly: Boolean = false): Boolean =
        backupContent.apply(config, fillOnly).also {
        folderHint.value = settings.folderHints.firstOrNull()?.takeIf { db.folders().observeAllOnce().isEmpty() }
    }

    // ---- Portable Den Lite → Portable Den
    /** Portable Den only: Lite is on this phone and the one-time question hasn't been answered. */
    val liteOffer = MutableStateFlow(false)
    /** A game folder to choose again (from Lite or a backup): the picker opens there. */
    val folderHint = MutableStateFlow<String?>(null)

    fun checkLiteOffer() = viewModelScope.launch(Dispatchers.IO) {
        if (Edition.isLite || settings.liteImportAsked) return@launch
        if (Edition.liteInstalled(getApplication())) liteOffer.value = true
    }

    fun dismissLiteOffer() { settings.liteImportAsked = true; liteOffer.value = false }
    fun dismissFolderHint() { settings.folderHints = emptyList(); folderHint.value = null }
    /** The folder picker came back: the hint is used up only when a folder was actually chosen. */
    fun folderHintAnswered(chosen: Boolean) {
        if (chosen) dismissFolderHint() else folderHint.value = null // asked again next time a backup or Lite import brings it
    }

    /** Copies Lite's saves, save states, settings, favourites and folder list into Portable Den. */
    fun importFromLite() = viewModelScope.launch(Dispatchers.IO) {
        settings.liteImportAsked = true
        liteOffer.value = false
        val app = getApplication<Application>()
        val msg = runCatching {
            // Only from the genuine Lite: its package and signing certificate, and the provider must be its own.
            check(Edition.liteInstalled(app)) { "Portable Den Lite isn't on this phone." }
            val owner = app.packageManager.resolveContentProvider(Edition.LITE_EXPORT_AUTHORITY, 0)?.packageName
            check(owner == Edition.LITE_PACKAGE) { "Update Portable Den Lite first." }
            // A Portable Den that's already in use keeps its own settings, layouts and favourites; Lite's
            // only fill a fresh one, and even then a setting or layout already changed here is kept.
            // Saves and states: whichever copy is newer wins.
            val fresh = db.folders().observeAllOnce().isEmpty() && db.games().observeLibraryOnce().isEmpty() &&
                File(app.filesDir, "states").walkTopDown().none { it.isFile }
            val summary = backupLock.withLock {
                val input = resolver.openInputStream(Uri.parse("content://${Edition.LITE_EXPORT_AUTHORITY}/backup.zip"))
                    ?: error("Portable Den Lite didn't answer.")
                input.use { BackupArchive.restore(it, app.filesDir, keepNewer = true, beforeStart = ::noGameOpen) }
            }
            if (fresh) applyBackupConfig(summary.config, fillOnly = true)
            else summary.config["library.txt"]?.let { applyBackupConfig(mapOf("library.txt" to it)) } // folder hint only
            "Brought over ${summary.files} save file${if (summary.files == 1) "" else "s"} from Portable Den Lite" +
                if (fresh) ", plus its settings and favourites" else ""
        }.getOrElse { "Couldn't copy from Portable Den Lite: ${it.message}" }
        status.update { it.copy(message = msg) }
    }

    fun setCover(game: Game, uri: Uri?) = viewModelScope.launch(Dispatchers.IO) {
        val kept = uri?.let { covers.keep(game, it) }
        if (uri != null && kept == null) { say("Portable Den couldn't read that picture"); return@launch }
        covers.forget(game)
        db.games().setCustomArt(game.id, kept?.toString())
    }

    private val _view = MutableStateFlow(settings.libraryView)
    val view: StateFlow<LibraryViewMode> = _view
    fun setView(v: LibraryViewMode) { settings.libraryView = v; _view.value = v }

    private suspend fun writeBackup(target: Uri): BackupArchive.Summary = backupLock.withLock { writeBackupUnlocked(target) }

    private suspend fun writeBackupUnlocked(target: Uri): BackupArchive.Summary {
        val titles = db.games().observeLibraryOnce().associate { it.saveKey to it.displayTitle }
        return BackupArchive.writeSafely(files, File(getApplication<Application>().cacheDir, "backup.zip"), titles, backupConfig(),
            target = { resolver.openOutputStream(target, "wt") ?: error("Can't write there") },
            readBack = { resolver.openInputStream(target) })
    }

    /**
     * The automatic backup files. The one recorded as the last verified good backup (for this folder)
     * is never written to; the next one goes to the other slot. File dates aren't trusted. With no
     * usable record (first run, or a new folder), no existing file is overwritten: a new file with a
     * unique name is created and becomes the good one once it checks out.
     */
    private suspend fun writeAutoBackup(tree: Uri): BackupArchive.Summary = backupLock.withLock {
        val app = getApplication<Application>()
        val dir = androidx.documentfile.provider.DocumentFile.fromTreeUri(app, tree) ?: error("Can't open that folder")
        val files = dir.listFiles().filter { it.isFile }
        val names = listOf("Portable Den auto-backup 1.zip", "Portable Den auto-backup 2.zip")
        val goodUri = settings.autoBackupGood?.takeIf { it.startsWith("$tree|") }?.substringAfter('|')
        val good = goodUri?.let { u -> files.firstOrNull { it.uri.toString() == u } }
        val doc = if (good != null) {
            // The slot that isn't the good one; created if it isn't there yet.
            val otherName = if (good.name == names[0]) names[1] else names[0]
            files.firstOrNull { it.name == otherName && it.uri != good.uri }
                ?: dir.createFile("application/zip", otherName) ?: error("Can't create a file there")
        } else {
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HHmmss", java.util.Locale.US).format(java.util.Date())
            dir.createFile("application/zip", "Portable Den auto-backup $stamp.zip") ?: error("Can't create a file there")
        }
        val summary = writeBackupUnlocked(doc.uri)
        settings.autoBackupGood = "$tree|${doc.uri}"
        summary
    }

    /**
     * Checked while the restore lock is held: a game process that is already running is refused, and
     * one started after this waits (its start-up takes the same lock) until the restore is finished.
     */
    private fun noGameOpen() =
        check(!com.quillandcell.portableden.emu.EmuProcess.isAlive(getApplication())) { "Close the game first, then try again." }


    /** Writes all game saves + save states into one .zip the player chose (SAF). */
    fun exportBackup(target: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val msg = runCatching {
            val summary = writeBackup(target)
            "Backed up ${summary.files} file${if (summary.files == 1) "" else "s"} " +
                "(%.1f MB) plus your settings and button layouts".format(summary.bytes / 1_048_576.0)
        }.getOrElse { "Backup failed: ${it.message}" }
        status.update { it.copy(message = msg) }
    }

    /** Restores a backup made by [exportBackup]. Same-named saves are replaced. */
    fun importBackup(source: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val msg = runCatching {
            // One restore or backup at a time (a second one would race on the same files).
            val summary = backupLock.withLock {
                val input = resolver.openInputStream(source) ?: error("Can't open that file")
                input.use { BackupArchive.restore(it, getApplication<Application>().filesDir, beforeStart = ::noGameOpen) }
            }
            val withConfig = applyBackupConfig(summary.config)
            "Restored ${summary.files} save file${if (summary.files == 1) "" else "s"}" +
                if (withConfig) " plus settings and button layouts" else ""
        }.getOrElse { "Restore failed: ${it.message}" }
        status.update { it.copy(message = msg) }
    }

    /** "Game settings…": this game's own value for [key], or back to all games with null. */
    fun setGameSetting(gameId: Long, key: String, value: String?) = updateSettings(gameId) { GamePrefs.with(it, key, value) }
    fun clearGameSettings(gameId: Long) = updateSettings(gameId) { GamePrefs.cleared(it) }
    /** The on-screen buttons' opacity for all games, in percent (from the sideways layout). */
    suspend fun allGamesOpacity(): Int = withContext(Dispatchers.IO) { (profiles.touchLayout(portrait = false).opacity * 100).roundToInt() }

    fun setPreset(gameId: Long, preset: GraphicsPreset?) = updateSettings(gameId) { it.copy(graphicsPreset = preset) }
    fun setUpscale(gameId: Long, factor: Int?) = updateSettings(gameId) { it.copy(upscaleFactor = factor) }
    fun setCoreOption(gameId: Long, key: String, value: String?) = updateSettings(gameId) {
        val now = CoreSettings.decode(it.coreOptions)
        it.copy(coreOptions = CoreSettings.encode(if (value == null) now - key else now + (key to value)).ifEmpty { null })
    }

    private fun updateSettings(gameId: Long, change: (GameSettings) -> GameSettings) =
        viewModelScope.launch(Dispatchers.IO) {
            val dao = db.gameSettings()
            dao.upsert(change(dao.get(gameId) ?: GameSettings(gameId)))
        }
}

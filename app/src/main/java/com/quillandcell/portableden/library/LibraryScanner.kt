package com.quillandcell.portableden.library

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.quillandcell.portableden.data.AppDatabase
import com.quillandcell.portableden.data.Game
import com.quillandcell.portableden.data.LibraryFolder
import com.quillandcell.portableden.data.markMissing
import com.quillandcell.portableden.disc.Archive
import com.quillandcell.portableden.disc.ArchiveStore
import com.quillandcell.portableden.disc.DiscInfo
import com.quillandcell.portableden.disc.DiscProbe
import com.quillandcell.portableden.disc.GameFiles
import com.quillandcell.portableden.disc.GameTitles
import com.quillandcell.portableden.disc.Region
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

data class ScanProgress(val folder: String, val filesChecked: Int, val gamesFound: Int)

/** [damaged]: game files that are there but can't be read (often a copy that didn't finish). */
data class ScanResult(val added: Int, val updated: Int, val missing: Int, val errors: Int, val damaged: Int = 0)

/** Builds the database row for a game file, keeping everything the player set on an earlier row. */
internal fun gameRow(
    existing: Game?, folderId: Long?, uri: String, relativePath: String, fileName: String, parentFolder: String,
    size: Long, modified: Long, info: DiscInfo,
) = Game(
    id = existing?.id ?: 0,
    folderId = folderId,
    documentUri = uri,
    relativePath = relativePath,
    fileName = fileName,
    fileSize = size,
    fileLastModified = modified,
    container = info.container,
    headerTitle = info.title,
    gameCode = info.discId,
    regionCode = Region.fromDiscId(info.discId).name,
    version = info.version,
    saveKey = DiscProbe.saveKey(info, fileName, parentFolder),
    homebrew = info.homebrew,
    displayTitle = existing?.displayTitle ?: GameTitles.pick(info, fileName, parentFolder),
    customArtUri = existing?.customArtUri,
    autoArtUri = existing?.autoArtUri,
    boxArtUri = existing?.boxArtUri,
    isFavorite = existing?.isFavorite ?: false,
    addedAt = existing?.addedAt ?: System.currentTimeMillis(),
    lastPlayedAt = existing?.lastPlayedAt,
    playTimeSeconds = existing?.playTimeSeconds ?: 0,
    missing = false,
)

/**
 * Walks a folder the player granted (OpenDocumentTree) and records every game in Room: disc images
 * and homebrew programs. Uses DocumentsContract queries directly (much faster than DocumentFile
 * for big folders) and reads only a few KB of each file. Unchanged files (same size + timestamp)
 * are skipped, so re-scans are near-instant.
 */
class LibraryScanner(
    private val resolver: ContentResolver, private val db: AppDatabase, private val filesDir: File, private val archives: ArchiveStore,
) {

    private data class Doc(val uri: Uri, val docId: String, val name: String, val mime: String, val size: Long, val modified: Long)
    private data class Dir(val docId: String, val name: String, val path: String, val depth: Int)

    suspend fun scan(folder: LibraryFolder, onProgress: (ScanProgress) -> Unit): ScanResult {
        val tree = Uri.parse(folder.treeUri)
        val seen = linkedSetOf<Long>()
        var checked = 0; var added = 0; var updated = 0; var errors = 0; var damaged = 0
        val games = db.games()

        val queue = ArrayDeque<Dir>().apply { add(Dir(DocumentsContract.getTreeDocumentId(tree), folder.displayName, "", 0)) }
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val dir = queue.removeFirst()
            val docs = children(tree, dir.docId)
            // A folder with an EBOOT.PBP is one program: its other .prx/.elf files are parts of it.
            val program = docs.any { it.name.equals("EBOOT.PBP", ignoreCase = true) }
            for (doc in docs) {
                if (doc.mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (dir.depth < MAX_DEPTH && !doc.name.startsWith(".")) queue.add(Dir(doc.docId, doc.name, "${dir.path}${doc.name}/", dir.depth + 1))
                    continue
                }
                val packed = Archive.isArchive(doc.name)
                if (!packed && !DiscProbe.isCandidate(doc.name)) continue
                if (program && doc.name.substringAfterLast('.').lowercase() in setOf("prx", "elf")) continue
                checked++
                val uri = doc.uri.toString()
                val existing = games.byDocument(uri)
                val path = dir.path + doc.name
                if (existing != null && existing.fileSize == doc.size && existing.fileLastModified == doc.modified) {
                    seen += existing.id
                    if (existing.missing || existing.folderId != folder.id || existing.relativePath != path) {
                        games.upsert(existing.copy(missing = false, folderId = folder.id, relativePath = path))
                    }
                } else {
                    val info = runCatching {
                        if (packed) archives.probe(doc.uri, doc.name)?.info else GameFiles.probe(resolver, doc.uri)
                    }.getOrElse { errors++; null } ?: run { if (doc.size > 1_000_000) damaged++; null } ?: continue
                    val game = gameRow(existing, folder.id, uri, path, doc.name, dir.name, doc.size, doc.modified, info)
                    GameFiles.saveIcon(filesDir, game.saveKey, info.icon)
                    val id = games.upsert(game).let { if (existing != null) existing.id else it }
                    seen += id
                    if (existing == null) added++ else updated++
                }
                onProgress(ScanProgress(folder.displayName, checked, seen.size))
            }
        }
        val before = games.inFolder(folder.id).count { !it.missing }
        games.markMissing(folder.id, seen)
        db.folders().markScanned(folder.id, System.currentTimeMillis())
        return ScanResult(added, updated, (before - seen.size).coerceAtLeast(0), errors, damaged)
    }

    private fun children(tree: Uri, parentId: String): List<Doc> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val out = mutableListOf<Doc>()
        runCatching {
            resolver.query(childrenUri, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    out += Doc(
                        uri = DocumentsContract.buildDocumentUriUsingTree(tree, id),
                        docId = id,
                        name = c.getString(1) ?: "",
                        mime = c.getString(2) ?: "",
                        size = if (c.isNull(3)) 0 else c.getLong(3),
                        modified = if (c.isNull(4)) 0 else c.getLong(4),
                    )
                }
            }
        }
        return out
    }

    companion object {
        const val MAX_DEPTH = 6
    }
}

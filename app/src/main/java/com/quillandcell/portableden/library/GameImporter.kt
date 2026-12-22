package com.quillandcell.portableden.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.quillandcell.portableden.data.AppDatabase
import com.quillandcell.portableden.disc.Archive
import com.quillandcell.portableden.disc.ArchiveStore
import com.quillandcell.portableden.disc.DiscInfo
import com.quillandcell.portableden.disc.DiscProbe
import com.quillandcell.portableden.disc.GameFiles
import java.io.File

/**
 * Turns a single game file (a SAF document URI) into a library entry. Used by "Open a single
 * file", by "Install homebrew" (.zip, .7z) and by launches from other apps (ES-DE, Daijisho, Beacon).
 */
class GameImporter(private val context: Context, private val db: AppDatabase) {
    private val resolver = context.contentResolver
    private val filesDir = context.filesDir

    sealed interface Result {
        /** [fromLibrary]: the same game was already in a library folder, so that entry is used. */
        data class Ok(val gameId: Long, val fromLibrary: Boolean) : Result
        data class NotAGame(val name: String) : Result
        data class Unreadable(val name: String) : Result
    }

    /** @param preferLibraryCopy use the library's entry for the same game, if there is one. */
    suspend fun import(uri: Uri, preferLibraryCopy: Boolean): Result {
        // Works only if the sender allowed it; otherwise access lasts while the game screen is open.
        runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val name = GameFiles.displayName(resolver, uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "game"
        if (Archive.isArchive(name)) return archive(uri, name, preferLibraryCopy)
        return try {
            add(uri, name, "", null, preferLibraryCopy) ?: Result.NotAGame(name)
        } catch (e: SecurityException) {
            Result.Unreadable(name)
        } catch (e: java.io.FileNotFoundException) {
            Result.Unreadable(name)
        } catch (e: java.io.IOException) {
            Result.NotAGame(name)
        }
    }

    /** A program in a .zip/.7z is installed for good; a disc stays packed and is unpacked when played. */
    private suspend fun archive(uri: Uri, name: String, preferLibraryCopy: Boolean): Result {
        val store = ArchiveStore(context)
        val inside = try {
            store.probe(uri, name)
        } catch (e: SecurityException) {
            return Result.Unreadable(name)
        } catch (e: java.io.IOException) {
            null
        } catch (e: RuntimeException) { // a damaged archive
            null
        } catch (e: OutOfMemoryError) {
            null
        } ?: return Result.NotAGame(name)
        if (inside.isProgram) {
            val start = try {
                store.open(uri, name, 0, System.currentTimeMillis(), {}, { false })
            } catch (e: java.io.IOException) {
                return Result.NotAGame(name)
            }
            return add(Uri.fromFile(start), start.name, start.parentFile?.name.orEmpty(), start) ?: Result.NotAGame(name)
        }
        return add(uri, name, "", null, preferLibraryCopy, inside.info) ?: Result.NotAGame(name)
    }

    private suspend fun add(
        uri: Uri, name: String, parent: String, file: File?, preferLibraryCopy: Boolean = false, known: DiscInfo? = null,
    ): Result? {
        val info = known ?: GameFiles.probe(resolver, uri) ?: return null
        val games = db.games()
        if (preferLibraryCopy) {
            games.bySaveKey(DiscProbe.saveKey(info, name, parent)).firstOrNull { it.folderId != null }?.let { return Result.Ok(it.id, true) }
        }
        val existing = games.byDocument(uri.toString())
        val row = gameRow(existing, existing?.folderId, uri.toString(), existing?.relativePath.orEmpty(), name, parent, file?.length() ?: 0, file?.lastModified() ?: 0, info)
        GameFiles.saveIcon(filesDir, row.saveKey, info.icon)
        val id = games.upsert(row).let { if (existing != null) existing.id else it }
        GameFiles.iconFile(filesDir, row.saveKey).takeIf { it.isFile }?.let { icon -> if (row.autoArtUri == null) games.setAutoArt(id, Uri.fromFile(icon).toString()) }
        return Result.Ok(id, false)
    }
}

package com.quillandcell.portableden.saves

import android.app.Application
import com.quillandcell.portableden.PortableDenApp
import com.quillandcell.portableden.data.AppSettings
import com.quillandcell.portableden.data.ProfileRepository
import com.quillandcell.portableden.input.TouchLayout

/**
 * The settings side of a backup (see [BackupArchive.CONFIG_FILES]): app settings, on-screen layouts,
 * favourites and play stats, and which game folders were added. Used by Backup / Restore and by the
 * Lite → Portable Den hand-over, so both carry exactly the same things.
 */
class BackupContent(app: Application) {
    private val db = (app as PortableDenApp).database
    private val settings = AppSettings(app)
    private val profiles = ProfileRepository(db)
    private val extras = GameExtras(db, app.filesDir)

    suspend fun titles(): Map<String, String> = db.games().observeLibraryOnce().associate { it.saveKey to it.displayTitle }

    suspend fun config(): Map<String, String> = mapOf(
        "settings.txt" to BackupArchive.encodeSettings(settings.exportPortable()),
        "touch-landscape.txt" to profiles.touchLayout(portrait = false).encode(),
        "touch-portrait.txt" to profiles.touchLayout(portrait = true).encode(),
        "games.json" to extras.export(),
        "library.txt" to db.folders().observeAllOnce().joinToString("\n") { it.treeUri },
    )

    /**
     * @param fillOnly the Lite hand-over: a setting or on-screen layout the player already changed here
     *   is kept; Lite's only fills what is still untouched.
     * @return true if [config] carried anything (backups made before v1.1 don't).
     */
    suspend fun apply(config: Map<String, String>, fillOnly: Boolean = false): Boolean {
        config["settings.txt"]?.let { settings.importPortable(BackupArchive.decodeSettings(it), onlyUnset = fillOnly) }
        config["touch-landscape.txt"]?.let {
            if (!fillOnly || untouched(portrait = false)) profiles.saveTouchLayout(TouchLayout.decode(it), portrait = false)
        }
        config["touch-portrait.txt"]?.let {
            if (!fillOnly || untouched(portrait = true))
                profiles.saveTouchLayout(TouchLayout.decode(it, TouchLayout.PORTRAIT_DEFAULT), portrait = true)
        }
        config["games.json"]?.let { extras.restore(it) }
        config["library.txt"]?.let { text ->
            val folders = text.lines().map { it.trim() }.filter { it.startsWith("content://") }
            if (folders.isNotEmpty() && db.folders().observeAllOnce().isEmpty()) settings.folderHints = folders
        }
        return config.isNotEmpty()
    }

    private suspend fun untouched(portrait: Boolean): Boolean =
        profiles.touchLayout(portrait).encode() ==
            (if (portrait) TouchLayout.PORTRAIT_DEFAULT else TouchLayout.DEFAULT).encode()
}

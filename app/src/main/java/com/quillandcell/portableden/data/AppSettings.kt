package com.quillandcell.portableden.data

import android.content.Context
import com.quillandcell.portableden.edition.Edition
import androidx.core.content.edit
import com.quillandcell.portableden.emu.GraphicsPreset
import com.quillandcell.portableden.emu.CoreSettings

enum class TouchVisibility(val label: String) {
    AUTO("Auto (hide while a controller is used)"),
    ALWAYS("Always show"),
    NEVER("Never show"),
}

/** How the game screen may rotate. */
enum class ScreenOrientation(val label: String) {
    LANDSCAPE("Landscape"),
    PORTRAIT("Portrait"),
    AUTO("Auto-rotate"),
}

/** Display filter drawn over the picture (never in save-state thumbnails or screenshots). */
enum class ScreenFilter(val label: String, val nativeId: Int) {
    NONE("Off", 0),
    SHARPEN("Sharpen", 3),
    SMOOTH("Smooth edges", 4),
    VIVID("Vivid colours", 6),
    LCD("Handheld LCD", 5),
    SCANLINES("Scanlines", 1),
    CRT("CRT", 2),
}

/** How the 16:9 picture fills a taller or wider screen. */
enum class ScaleMode(val label: String, val nativeId: Int) {
    FIT("Fit", 0), ZOOM("Fill (crop edges)", 2), STRETCH("Stretch", 1), INTEGER("Whole pixels", 3),
}

enum class LibraryViewMode(val label: String) { GRID("Grid"), TALL("Box art"), LIST("List") }

enum class SortOrder(val label: String) {
    TITLE("A–Z"), RECENT("Recently played"), MOST("Most played"), ADDED("Recently added"),
}

/**
 * App-wide preferences. Small and read at screen start, so plain SharedPreferences are
 * fine (the :emu process reads them fresh each launch).
 */
class AppSettings(context: Context) {
    // The library and the game (":emu") are separate processes: re-read the file when it changed in the
    // other one, so neither works from (and later writes back) an old copy.
    @Suppress("DEPRECATION")
    private val prefs = context.applicationContext.getSharedPreferences("portableden_settings", Context.MODE_MULTI_PROCESS)
    private val appContext = context.applicationContext

    /**
     * Portable Den Lite without the paid app: power features read as off (HD, filters, rewind, tilt,
     * texture packs, crash recovery, automatic backup). What's stored is kept, so nothing is lost
     * and it all comes back the moment the app unlocks.
     */
    private val locked get() = Edition.locked(appContext)

    var defaultPreset: GraphicsPreset
        get() = enumOr(prefs.getString(KEY_PRESET, null), GraphicsPreset.HD)
            .let { if (locked && it.factor > 1) GraphicsPreset.ORIGINAL else it }
        set(v) = prefs.edit { putString(KEY_PRESET, v.name) }

    var touchVisibility: TouchVisibility
        get() = enumOr(prefs.getString(KEY_TOUCH, null), TouchVisibility.AUTO)
        set(v) = prefs.edit { putString(KEY_TOUCH, v.name) }

    var haptics: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS, true)
        set(v) = prefs.edit { putBoolean(KEY_HAPTICS, v) }

    var showFps: Boolean
        get() = prefs.getBoolean(KEY_FPS, false)
        set(v) = prefs.edit { putBoolean(KEY_FPS, v) }

    /** Write the Auto slot when leaving a game (and when the app goes to the background). */
    var autoSaveOnExit: Boolean
        get() = prefs.getBoolean(KEY_AUTOSAVE, true)
        set(v) = prefs.edit { putBoolean(KEY_AUTOSAVE, v) }

    /** Continue from the Auto slot when a game starts (with a "Start fresh" escape hatch). */
    var autoResume: Boolean
        get() = prefs.getBoolean(KEY_AUTORESUME, true)
        set(v) = prefs.edit { putBoolean(KEY_AUTORESUME, v) }

    /** Speed used by the fast-forward toggle (2-8x). */
    var fastForwardSpeed: Int
        get() = prefs.getInt(KEY_FF, 2).coerceIn(2, 8)
        set(v) = prefs.edit { putInt(KEY_FF, v.coerceIn(2, 8)) }

    /** Advanced settings changed for every game (see CoreSettings). */
    var coreDefaults: Map<String, String>
        get() = CoreSettings.decode(prefs.getString(KEY_CORE, null)).let { if (locked) it - CoreSettings.LOCKED_KEYS else it }
        set(v) = prefs.edit { putString(KEY_CORE, CoreSettings.encode(v)) }

    /** Resolution for every game, or null to follow the graphics choice. */
    var defaultUpscale: Int?
        get() = prefs.getInt(KEY_UPSCALE, 0).takeIf { it in CoreSettings.UPSCALE_CHOICES && !locked }
        set(v) = prefs.edit { putInt(KEY_UPSCALE, v ?: 0) }

    var scaleMode: ScaleMode
        get() = enumOr(prefs.getString(KEY_SCALE, null), ScaleMode.FIT)
        set(v) = prefs.edit { putString(KEY_SCALE, v.name) }

    /** Seconds between rewind snapshots, 0 = rewind off (it needs about 200 MB of memory). */
    var rewindSeconds: Int
        get() = prefs.getInt(KEY_REWIND, 0).let { if (it in REWIND_CHOICES && !locked) it else 0 }
        set(v) = prefs.edit { putInt(KEY_REWIND, if (v in REWIND_CHOICES) v else 0) }

    /** Steer the analog stick by tilting the phone. */
    var tilt: Boolean
        get() = prefs.getBoolean(KEY_TILT, false) && !locked
        set(v) = prefs.edit { putBoolean(KEY_TILT, v) }

    /** Tilt needed for full stick, in degrees (smaller = more sensitive). */
    var tiltDegrees: Int
        get() = prefs.getInt(KEY_TILT_DEG, 20).coerceIn(8, 45)
        set(v) = prefs.edit { putInt(KEY_TILT_DEG, v.coerceIn(8, 45)) }

    var orientation: ScreenOrientation
        get() = enumOr(prefs.getString(KEY_ORIENTATION, null), ScreenOrientation.LANDSCAPE)
        set(v) = prefs.edit { putString(KEY_ORIENTATION, v.name) }

    var screenFilter: ScreenFilter
        get() = if (locked) ScreenFilter.NONE else enumOr(prefs.getString(KEY_FILTER, null), ScreenFilter.NONE)
        set(v) = prefs.edit { putString(KEY_FILTER, v.name) }

    /** Use imported hi-res texture packs (only matters for games that have one). */
    var hiResTextures: Boolean
        get() = prefs.getBoolean(KEY_HIRES, true) && !locked
        set(v) = prefs.edit { putBoolean(KEY_HIRES, v) }

    /** Box art downloads: null until the player has answered the one-time question. */
    var coverDownload: Boolean?
        get() = if (prefs.contains(KEY_COVER_DOWNLOAD)) prefs.getBoolean(KEY_COVER_DOWNLOAD, false) else null
        set(v) = prefs.edit { if (v == null) remove(KEY_COVER_DOWNLOAD) else putBoolean(KEY_COVER_DOWNLOAD, v) }

    /** Automatic downloads wait for a connection that doesn't use up a data plan. */
    var coverWifiOnly: Boolean
        get() = prefs.getBoolean(KEY_COVER_WIFI, true)
        set(v) = prefs.edit { putBoolean(KEY_COVER_WIFI, v) }

    /** Set by "Clear cover cache", so the pictures don't come straight back; "Refresh covers" ends it. */
    var coversPaused: Boolean
        get() = prefs.getBoolean(KEY_COVER_PAUSED, false)
        set(v) = prefs.edit { putBoolean(KEY_COVER_PAUSED, v) }

    var librarySort: SortOrder
        get() = enumOr(prefs.getString(KEY_LIBRARY_SORT, null), SortOrder.TITLE)
        set(v) = prefs.edit { putString(KEY_LIBRARY_SORT, v.name) }

    /** How the library is laid out: grid, box art or list. */
    var libraryView: LibraryViewMode
        get() = enumOr(prefs.getString(KEY_LIBRARY_VIEW, null), LibraryViewMode.GRID)
        set(v) = prefs.edit { putString(KEY_LIBRARY_VIEW, v.name) }

    /** Folder of the player's own cover pictures (persisted tree URI), or null. */
    var coverFolderUri: String?
        get() = prefs.getString(KEY_COVER_FOLDER, null)
        set(v) = prefs.edit { putString(KEY_COVER_FOLDER, v) }

    /** File the automatic backup is written to (persisted document URI), or null = off. */
    var autoBackupUri: String?
        get() = prefs.getString(KEY_AUTO_BACKUP, null)?.takeIf { !locked }
        set(v) = prefs.edit { putString(KEY_AUTO_BACKUP, v) }

    /** The automatic backup file last written and verified in full: never the next one written. */
    var autoBackupGood: String?
        get() = prefs.getString("auto_backup_good", null)
        set(v) = prefs.edit { putString("auto_backup_good", v) }

    var lastAutoBackupAt: Long
        get() = prefs.getLong(KEY_AUTO_BACKUP_AT, 0L)
        set(v) = prefs.edit { putLong(KEY_AUTO_BACKUP_AT, v) }

    /** Game volume, 0-100 %, on top of the phone's media volume. */
    var gameVolume: Int
        get() = prefs.getInt(KEY_VOLUME, 100).coerceIn(0, 100)
        set(v) = prefs.edit { putInt(KEY_VOLUME, v.coerceIn(0, 100)) }

    /** Portable Den: the one-time "bring over your Lite saves" question was answered. */
    var liteImportAsked: Boolean
        get() = prefs.getBoolean(KEY_LITE_ASKED, false)
        set(v) = prefs.edit { putBoolean(KEY_LITE_ASKED, v) }

    /**
     * Game folders from a backup or from Lite (tree URIs). Access to a folder can't move between apps
     * or phones, so these only tell the folder picker where to open.
     */
    var folderHints: List<String>
        get() = prefs.getString(KEY_FOLDER_HINTS, null).orEmpty().lines().filter { it.isNotBlank() }
        set(v) = prefs.edit { if (v.isEmpty()) remove(KEY_FOLDER_HINTS) else putString(KEY_FOLDER_HINTS, v.joinToString("\n")) }

    /** Crash insurance: write a rolling recovery state every N minutes while playing (0 = off). */
    var recoveryMinutes: Int
        get() = if (locked) 0 else prefs.getInt(KEY_RECOVERY, 5).let { if (it in RECOVERY_CHOICES) it else 5 }
        set(v) = prefs.edit { putInt(KEY_RECOVERY, if (v in RECOVERY_CHOICES) v else 5) }

    /**
     * Settings that mean the same thing on another phone, for Portable Den's backup .zip. Folder and
     * file choices are left out: their access permission can't move between devices.
     */
    fun exportPortable(): Map<String, String> =
        prefs.all.filterKeys { it in PORTABLE_KEYS }.mapValues { (_, v) -> "${typeTag(v)}:$v" }

    /**
     * Applies [exportPortable] output; unknown keys and malformed values are ignored. With [onlyUnset],
     * a setting the player has already chosen here is kept.
     */
    fun importPortable(values: Map<String, String>, onlyUnset: Boolean = false) = prefs.edit {
        for ((k, tagged) in values) {
            if (k !in PORTABLE_KEYS) continue
            if (onlyUnset && prefs.contains(k)) continue
            val (tag, raw) = tagged.split(':', limit = 2).takeIf { it.size == 2 } ?: continue
            when (tag) {
                "b" -> raw.toBooleanStrictOrNull()?.let { putBoolean(k, it) }
                "i" -> raw.toIntOrNull()?.let { putInt(k, it) }
                "l" -> raw.toLongOrNull()?.let { putLong(k, it) }
                "f" -> raw.toFloatOrNull()?.let { putFloat(k, it) }
                "s" -> putString(k, raw)
            }
        }
    }

    /**
     * After Android restores this app's settings on a new phone, the saved folder/file choices
     * arrive without their access grant. Forget those so the player is simply asked again.
     */
    fun dropUrisWithoutPermission(resolver: android.content.ContentResolver) {
        val granted = resolver.persistedUriPermissions.map { it.uri.toString() }.toSet()
        if (coverFolderUri?.let { it !in granted } == true) coverFolderUri = null
        if (autoBackupUri?.let { it !in granted } == true) autoBackupUri = null
    }

    private fun typeTag(v: Any?) = when (v) {
        is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is Float -> "f"; else -> "s"
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        name?.let { n -> enumValues<T>().firstOrNull { it.name == n } } ?: default

    companion object {
        private const val KEY_PRESET = "default_preset"
        private const val KEY_TOUCH = "touch_visibility"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_FPS = "show_fps"
        private const val KEY_CORE = "core_options"
        private const val KEY_UPSCALE = "upscale"
        private const val KEY_SCALE = "scale_mode"
        private const val KEY_REWIND = "rewind_seconds"
        private const val KEY_TILT = "tilt"
        private const val KEY_TILT_DEG = "tilt_degrees"
        private const val KEY_AUTOSAVE = "auto_save_on_exit"
        private const val KEY_AUTORESUME = "auto_resume"
        private const val KEY_FF = "fast_forward_speed"
        private const val KEY_ORIENTATION = "orientation"
        private const val KEY_FILTER = "screen_filter"
        private const val KEY_HIRES = "hires_textures"
        private const val KEY_LIBRARY_VIEW = "library_view"
        private const val KEY_LIBRARY_SORT = "library_sort"
        private const val KEY_COVER_DOWNLOAD = "cover_download"
        private const val KEY_COVER_WIFI = "cover_wifi_only"
        private const val KEY_COVER_PAUSED = "covers_paused"
        private const val KEY_COVER_FOLDER = "cover_folder_uri"
        private const val KEY_AUTO_BACKUP = "auto_backup_uri"
        private const val KEY_AUTO_BACKUP_AT = "auto_backup_at"
        private const val KEY_VOLUME = "game_volume"
        private const val KEY_RECOVERY = "recovery_minutes"
        private const val KEY_LITE_ASKED = "lite_import_asked"
        private const val KEY_FOLDER_HINTS = "folder_hints"

        val RECOVERY_CHOICES = listOf(0, 2, 5, 10)
        val REWIND_CHOICES = listOf(0, 1, 2, 5)

        /** Everything except device-bound folder/file permissions and backup bookkeeping. */
        private val PORTABLE_KEYS = setOf(
            KEY_PRESET, KEY_TOUCH, KEY_HAPTICS, KEY_FPS, KEY_CORE, KEY_UPSCALE, KEY_SCALE, KEY_REWIND, KEY_TILT, KEY_TILT_DEG, KEY_AUTOSAVE,
            KEY_AUTORESUME, KEY_FF, KEY_ORIENTATION, KEY_FILTER, KEY_HIRES, KEY_VOLUME, KEY_RECOVERY,
            KEY_LIBRARY_VIEW, KEY_LIBRARY_SORT,
        )
    }
}

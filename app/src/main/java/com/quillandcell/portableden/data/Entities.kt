package com.quillandcell.portableden.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.quillandcell.portableden.emu.GraphicsPreset
import com.quillandcell.portableden.disc.GameContainer

/** A folder the player granted with OpenDocumentTree (persisted URI permission). */
@Entity(tableName = "library_folders", indices = [Index(value = ["tree_uri"], unique = true)])
data class LibraryFolder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "tree_uri") val treeUri: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    @ColumnInfo(name = "last_scan_at") val lastScanAt: Long? = null,
)

/**
 * One game file in the player's own storage. We store where it is and what it
 * says about itself, never the game.
 */
@Entity(
    tableName = "games",
    foreignKeys = [ForeignKey(
        entity = LibraryFolder::class, parentColumns = ["id"], childColumns = ["folder_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [
        Index(value = ["document_uri"], unique = true),
        Index(value = ["folder_id"]),
        Index(value = ["save_key"]),
        Index(value = ["game_code"]),
    ],
)
data class Game(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "folder_id") val folderId: Long?,             // null = opened as a single file
    @ColumnInfo(name = "document_uri") val documentUri: String,
    /** Path inside the library folder ("" for a single file): the core opens discs through it. */
    @ColumnInfo(name = "relative_path") val relativePath: String = "",
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "file_size") val fileSize: Long,
    @ColumnInfo(name = "file_last_modified") val fileLastModified: Long,
    val container: GameContainer,
    // --- header (read from the file by DiscProbe) ---
    @ColumnInfo(name = "header_title") val headerTitle: String,
    @ColumnInfo(name = "game_code") val gameCode: String,
    @ColumnInfo(name = "region_code") val regionCode: String,
    val version: String,
    /** Names saves, states, icon and settings: the disc ID, or a stable hash for homebrew. */
    @ColumnInfo(name = "save_key") val saveKey: String,
    val homebrew: Boolean = false,
    // --- player-facing ---
    @ColumnInfo(name = "display_title") val displayTitle: String,
    @ColumnInfo(name = "custom_art_uri") val customArtUri: String? = null,
    /** Found automatically: the icon inside the game, else a picture named like it, else downloaded box art. */
    @ColumnInfo(name = "auto_art_uri") val autoArtUri: String? = null,
    /** For the Box art view: a picture named like the game, else downloaded box art. */
    @ColumnInfo(name = "box_art_uri") val boxArtUri: String? = null,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean = false,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    @ColumnInfo(name = "last_played_at") val lastPlayedAt: Long? = null,
    @ColumnInfo(name = "play_time_seconds") val playTimeSeconds: Long = 0,
    @ColumnInfo(name = "missing") val missing: Boolean = false,          // file vanished on last scan
)

/**
 * Per-game overrides. A row exists only when the player (or the built-in per-game
 * defaults table, Phase 4) changed something; otherwise app-wide defaults apply.
 */
@Entity(
    tableName = "game_settings",
    foreignKeys = [
        ForeignKey(entity = Game::class, parentColumns = ["id"], childColumns = ["game_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ControllerProfile::class, parentColumns = ["id"], childColumns = ["controller_profile_id"],
            onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("controller_profile_id")],
)
data class GameSettings(
    @PrimaryKey @ColumnInfo(name = "game_id") val gameId: Long,
    @ColumnInfo(name = "graphics_preset") val graphicsPreset: GraphicsPreset? = null,
    @ColumnInfo(name = "upscale_factor") val upscaleFactor: Int? = null,        // 1..6
    @ColumnInfo(name = "controller_profile_id") val controllerProfileId: Long? = null,
    @ColumnInfo(name = "last_used_slot") val lastUsedSlot: Int? = null,
    /** This game's own advanced settings (CoreSettings.encode), or null. */
    @ColumnInfo(name = "core_options") val coreOptions: String? = null,
    /** Button layout for this game only (GamepadProfile.encodeButtons), else per controller. */
    @ColumnInfo(name = "button_map") val buttonMap: String? = null,
    /** This game's own screen and play choices (GamePrefs.encode), or null. */
    @ColumnInfo(name = "overrides") val overrides: String? = null,
)

/** A cheat code for one game (CWCheat format, one "0xXXXXXXXX 0xYYYYYYYY" per line). */
@Entity(
    tableName = "cheats",
    foreignKeys = [ForeignKey(entity = Game::class, parentColumns = ["id"], childColumns = ["game_id"],
        onDelete = ForeignKey.CASCADE)],
    indices = [Index("game_id")],
)
data class Cheat(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "game_id") val gameId: Long,
    val name: String,
    val code: String,
    val enabled: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
)

/** Save-state slot. slot 0 = auto-save on exit; 1..n = manual slots (unlimited). */
@Entity(
    tableName = "save_states",
    foreignKeys = [ForeignKey(entity = Game::class, parentColumns = ["id"], childColumns = ["game_id"],
        onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["game_id", "slot"], unique = true)],
)
data class SaveStateSlot(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "game_id") val gameId: Long,
    val slot: Int,
    @ColumnInfo(name = "state_path") val statePath: String,          // app-private files/states/...
    @ColumnInfo(name = "thumbnail_path") val thumbnailPath: String?, // PNG captured from the frame
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "core_version") val coreVersion: String,      // states are core-version specific
)

enum class ControllerLayout { MODERN_GAMEPAD, SMART_TOUCH, CUSTOM, SMART_TOUCH_PORTRAIT }

/**
 * A controller layout. Built-in rows (Modern Gamepad, Smart Touch) are seeded on first run;
 * custom profiles store their button map as JSON so the schema stays stable.
 */
@Entity(tableName = "controller_profiles", indices = [Index(value = ["name"], unique = true)])
data class ControllerProfile(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val layout: ControllerLayout,
    @ColumnInfo(name = "is_builtin") val isBuiltIn: Boolean,
    @ColumnInfo(name = "device_descriptor") val deviceDescriptor: String? = null, // InputDevice.descriptor
    @ColumnInfo(name = "mapping_json") val mappingJson: String = "{}",
    @ColumnInfo(name = "stick_deadzone") val stickDeadzone: Float = 0.15f,
    @ColumnInfo(name = "touch_layout_json") val touchLayoutJson: String? = null,  // positions/scales
)

data class GameWithSettings(
    @Embedded val game: Game,
    @Relation(parentColumn = "id", entityColumn = "game_id") val settings: GameSettings?,
)

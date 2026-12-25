package com.quillandcell.portableden.data

import com.quillandcell.portableden.emu.GraphicsPreset

/** What every game uses unless it has its own choice (a snapshot of [AppSettings]). */
data class AllGames(
    val orientation: ScreenOrientation = ScreenOrientation.LANDSCAPE,
    val scaleMode: ScaleMode = ScaleMode.FIT,
    val screenFilter: ScreenFilter = ScreenFilter.NONE,
    val fastForwardSpeed: Int = 2,
    val touchVisibility: TouchVisibility = TouchVisibility.AUTO,
    val autoResume: Boolean = true,
    val tilt: Boolean = false,
    val preset: GraphicsPreset = GraphicsPreset.HD,
    /** Resolution for every game, or null to follow the graphics choice. */
    val upscale: Int? = null,
)

fun AppSettings.allGames() = AllGames(
    orientation, scaleMode, screenFilter, fastForwardSpeed, touchVisibility, autoResume, tilt, defaultPreset, defaultUpscale,
)

/**
 * One game's settings ("Game settings…"). Each setting in [KEYS] reads the game's own choice when it
 * has one and the all-games value otherwise. Graphics and resolution are kept in their own columns of
 * [GameSettings]; the rest in [GameSettings.overrides]. Removing a game removes its row, and with it
 * these choices.
 */
class GamePrefs(val all: AllGames, val settings: GameSettings?) {
    companion object {
        const val ORIENTATION = "orientation"
        const val SCALE = "scale_mode"
        const val FILTER = "screen_filter"
        const val GRAPHICS = "graphics"
        const val RESOLUTION = "resolution"
        const val FF = "fast_forward_speed"
        const val CONTROLS = "touch_visibility"
        const val OPACITY = "button_opacity"
        const val RESUME = "auto_resume"
        const val TILT = "tilt"

        /** Kept in [GameSettings.overrides]. */
        val STORED = listOf(ORIENTATION, SCALE, FILTER, FF, CONTROLS, OPACITY, RESUME, TILT)
        /** Every setting a game can have its own value for. */
        val KEYS = listOf(ORIENTATION, SCALE, FILTER, GRAPHICS, RESOLUTION, FF, CONTROLS, OPACITY, RESUME, TILT)

        val FF_CHOICES = listOf(2, 3, 4, 8)
        val OPACITY_CHOICES = listOf(30, 50, 70, 85, 100)

        fun decode(text: String?): Map<String, String> = text.orEmpty().lineSequence().mapNotNull { line ->
            val i = line.indexOf('=')
            if (i <= 0) null else line.substring(0, i) to line.substring(i + 1)
        }.filter { it.first in STORED }.toMap()

        fun encode(values: Map<String, String>): String? =
            values.filterKeys { it in STORED }.toSortedMap().entries.joinToString("\n") { "${it.key}=${it.value}" }.ifEmpty { null }

        /** [settings] with this game's own value for [key] set, or removed when [value] is null. */
        fun with(settings: GameSettings, key: String, value: String?): GameSettings = when (key) {
            GRAPHICS -> settings.copy(graphicsPreset = value?.let { v -> GraphicsPreset.entries.firstOrNull { it.name == v } })
            RESOLUTION -> settings.copy(upscaleFactor = value?.toIntOrNull()?.takeIf { it in 1..6 })
            in STORED -> {
                val now = decode(settings.overrides).toMutableMap()
                if (value == null) now.remove(key) else now[key] = value
                settings.copy(overrides = encode(now))
            }
            else -> settings
        }

        /** Back to the all-games values for everything in [KEYS]. */
        fun cleared(settings: GameSettings) = settings.copy(graphicsPreset = null, upscaleFactor = null, overrides = null)

        private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
            name?.let { n -> enumValues<T>().firstOrNull { it.name == n } } ?: default
    }

    private val own = decode(settings?.overrides)

    fun hasOwn(key: String) = when (key) {
        GRAPHICS -> settings?.graphicsPreset != null
        RESOLUTION -> settings?.upscaleFactor != null
        else -> key in own
    }

    fun ownKeys(): Set<String> = KEYS.filter { hasOwn(it) }.toSet()
    fun ownCount() = KEYS.count { hasOwn(it) }

    val orientation get() = enumOr(own[ORIENTATION], all.orientation)
    val scaleMode get() = enumOr(own[SCALE], all.scaleMode)
    val screenFilter get() = enumOr(own[FILTER], all.screenFilter)
    val preset get() = settings?.graphicsPreset ?: all.preset
    /** The resolution used; [allGamesResolution] when the game has no own value. */
    val resolution get() = settings?.upscaleFactor ?: allGamesResolution
    val allGamesResolution get() = all.upscale ?: preset.factor
    val fastForwardSpeed get() = own[FF]?.toIntOrNull()?.coerceIn(2, 8) ?: all.fastForwardSpeed
    val touchVisibility get() = enumOr(own[CONTROLS], all.touchVisibility)
    /** This game's own button opacity in percent, or null to use the on-screen layout's own. */
    val buttonOpacity get() = own[OPACITY]?.toIntOrNull()?.coerceIn(10, 100)
    val autoResume get() = own[RESUME]?.toBooleanStrictOrNull() ?: all.autoResume
    val tilt get() = own[TILT]?.toBooleanStrictOrNull() ?: all.tilt
}

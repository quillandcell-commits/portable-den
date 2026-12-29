package com.quillandcell.portableden.emu

/** The three player-facing graphics choices. No plugin jargon. */
enum class GraphicsPreset(val label: String, val summary: String, val factor: Int) {
    ORIGINAL("Original", "The console's own resolution. Closest to the real screen.", 1),
    HD("HD 2×", "Four times the pixels, much sharper 3D. Best on most phones.", 2),
    PERFORMANCE("Fast", "Lowest cost settings and automatic frame skip, for older or budget phones.", 1);

    fun coreOptions(): Map<String, String> = if (this == PERFORMANCE) mapOf(
        "ppsspp_auto_frameskip" to "enabled",
        "ppsspp_frameskip" to "2",
        "ppsspp_lower_resolution_for_effects" to "Balanced",
        "ppsspp_texture_anisotropic_filtering" to "disabled",
    ) else emptyMap()
}

/** One setting a player can change for every game or for one game. */
data class CoreSetting(
    val key: String,
    val group: String,
    val label: String,
    val help: String?,
    /** core value -> what the player sees; the first one is the default. */
    val choices: List<Pair<String, String>>,
    val needsRestart: Boolean = false,
) {
    val default: String get() = choices.first().first
    fun labelOf(value: String) = choices.firstOrNull { it.first == value }?.second ?: value
}

/**
 * Every advanced setting, in one table: the Settings screen, the game sheet and the pause menu are
 * all drawn from it, and CoreOptionsTest checks each key and value against the core's own list.
 */
object CoreSettings {
    private val OFF_ON = listOf("disabled" to "Off", "enabled" to "On")
    private val ON_OFF = OFF_ON.reversed()

    val ALL = listOf(
        CoreSetting("ppsspp_frameskip", "Speed", "Frame skip", "Draws fewer frames so a slow phone can keep up. Sound and game speed stay right.",
            listOf("disabled" to "Off", "1" to "1", "2" to "2", "3" to "3", "4" to "4")),
        CoreSetting("ppsspp_auto_frameskip", "Speed", "Skip only when needed", "Uses the frame skip above only while the game is running slow.", OFF_ON),
        CoreSetting("ppsspp_locked_cpu_speed", "Speed", "Console CPU speed",
            "Raising it can smooth out games that ran below full speed on the real thing. Lowering it can help a slow phone. Some games dislike changes.",
            listOf("disabled" to "Automatic", "222MHz" to "222 MHz", "266MHz" to "266 MHz", "333MHz" to "333 MHz", "444MHz" to "444 MHz", "555MHz" to "555 MHz", "666MHz" to "666 MHz")),
        CoreSetting("ppsspp_skip_buffer_effects", "Speed", "Skip buffer effects", "Faster, but many games lose effects or show a black screen.", OFF_ON),
        CoreSetting("ppsspp_skip_gpu_readbacks", "Speed", "Skip GPU readbacks", "Faster in a few games, may break some effects.", OFF_ON),
        CoreSetting("ppsspp_lower_resolution_for_effects", "Speed", "Cheaper glow and blur", "Draws full-screen effects at a lower resolution.",
            listOf("disabled" to "Off", "Safe" to "Safe", "Balanced" to "Balanced", "Aggressive" to "Strong")),
        CoreSetting("ppsspp_inflight_frames", "Speed", "Frames buffered ahead", "Fewer = quicker response to buttons. More = smoother on slow phones.",
            listOf("Up to 1" to "1", "No buffer" to "0", "Up to 2" to "2")),

        CoreSetting("ppsspp_texture_filtering", "Textures", "Texture filtering", null,
            listOf("Auto" to "Automatic", "Nearest" to "Pixelated", "Linear" to "Smooth", "Auto max quality" to "Best quality")),
        CoreSetting("ppsspp_texture_anisotropic_filtering", "Textures", "Sharper floors and roads", "Anisotropic filtering.",
            listOf("16x" to "16×", "8x" to "8×", "4x" to "4×", "2x" to "2×", "disabled" to "Off")),
        CoreSetting("ppsspp_smart_2d_texture_filtering", "Textures", "Keep 2D art crisp", "Turns smoothing off for flat 2D pictures only.", OFF_ON),
        CoreSetting("ppsspp_texture_scaling_level", "Textures", "Texture upscaling", "Redraws low-resolution textures larger. Needs a fast phone.",
            listOf("disabled" to "Off", "2x" to "2×", "3x" to "3×", "4x" to "4×", "5x" to "5×")),
        CoreSetting("ppsspp_texture_scaling_type", "Textures", "Upscaling style", null,
            listOf("xbrz" to "xBRZ", "hybrid" to "Hybrid", "bicubic" to "Bicubic", "hybrid_bicubic" to "Hybrid + bicubic")),
        CoreSetting("ppsspp_texture_deposterize", "Textures", "Smooth colour bands", "Removes banding that upscaling can bring out.", OFF_ON),

        CoreSetting("ppsspp_language", "Console", "Game language", "Games that support it start in this language.",
            listOf("Automatic" to "Automatic", "English" to "English", "Spanish" to "Español", "French" to "Français", "German" to "Deutsch", "Italian" to "Italiano",
                "Portuguese" to "Português", "Dutch" to "Nederlands", "Russian" to "Русский", "Japanese" to "日本語", "Korean" to "한국어",
                "Chinese Traditional" to "繁體中文", "Chinese Simplified" to "简体中文"), needsRestart = true),
        CoreSetting("ppsspp_button_preference", "Console", "Confirm button", "Used by the console's own dialogs (saving, for example).",
            listOf("Cross" to "✕", "Circle" to "○"), needsRestart = true),
        CoreSetting("ppsspp_psp_model", "Console", "Console memory", "64 MB suits nearly everything. A few early homebrew programs want 32 MB.",
            listOf("psp_2000_3000" to "64 MB", "psp_1000" to "32 MB"), needsRestart = true),

        CoreSetting("ppsspp_io_timing_method", "Compatibility", "Disc speed", "Try “Like a real disc” if a game hangs while loading.",
            listOf("Fast" to "Fast", "Host" to "Phone's own", "Simulate UMD delays" to "Like a real disc")),
        CoreSetting("ppsspp_cpu_core", "Compatibility", "CPU emulation", "Change only if one game crashes: the others are much slower.",
            listOf("JIT" to "Fast", "IR JIT" to "Safer", "Interpreter" to "Slowest"), needsRestart = true),
        CoreSetting("ppsspp_fast_memory", "Compatibility", "Fast memory", "Turn off only for a game that crashes.", ON_OFF, needsRestart = true),
        CoreSetting("ppsspp_software_rendering", "Compatibility", "Software renderer", "Draws everything on the CPU. Very slow, for checking graphics problems.", OFF_ON, needsRestart = true),
    )

    private val byKey = ALL.associateBy { it.key }

    /** Always sent, not shown: things the app itself takes care of. */
    val FIXED = mapOf(
        "ppsspp_backend" to "opengl",
        "ppsspp_memstick_inserted" to "enabled",
        "ppsspp_analog_deadzone" to "0.0", // the app's own deadzones apply first
        "ppsspp_analog_is_circular" to "disabled",
        "ppsspp_enable_wlan" to "disabled", // no networking in games; den_no_network.c also blocks it in the core
        "ppsspp_frameskiptype" to "Number of frames",
    )

    fun encode(values: Map<String, String>): String = values.toSortedMap().entries.joinToString(";") { "${it.key}=${it.value}" }

    /** Unknown keys and values are dropped, so old settings can never confuse a newer version. */
    fun decode(text: String?): Map<String, String> = text.orEmpty().split(';').mapNotNull { part ->
        val i = part.indexOf('=')
        if (i <= 0) return@mapNotNull null
        val k = part.substring(0, i); val v = part.substring(i + 1)
        if (byKey[k]?.choices?.any { it.first == v } == true) k to v else null
    }.toMap()

    /** Everything the core is told. Order of strength: this game's own choices, the player's defaults, the preset. */
    fun build(
        preset: GraphicsPreset, upscale: Int?, defaults: Map<String, String>, game: Map<String, String>,
        texturePacks: Boolean, cheats: Boolean,
    ): Map<String, String> = ALL.associate { it.key to it.default } + preset.coreOptions() + defaults + game + FIXED + mapOf(
        "ppsspp_internal_resolution" to resolution(upscale ?: preset.factor),
        "ppsspp_texture_replacement" to if (texturePacks) "enabled" else "disabled",
        "ppsspp_cheats" to if (cheats) "enabled" else "disabled",
    )

    val UPSCALE_CHOICES = 1..6

    /** Advanced settings that are HD features, so part of the full edition (texture upscaling). */
    val LOCKED_KEYS = setOf("ppsspp_texture_scaling_level", "ppsspp_texture_scaling_type", "ppsspp_texture_deposterize")
    fun resolution(factor: Int): String = factor.coerceIn(UPSCALE_CHOICES).let { "${480 * it}x${272 * it}" }

    fun restartNeeded(running: Map<String, String>, wanted: Map<String, String>): Boolean =
        ALL.any { it.needsRestart && running[it.key] != wanted[it.key] }
}

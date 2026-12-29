package com.quillandcell.portableden.licenses

/**
 * Components shipped in the APK and the license each one is under. The full texts live
 * in assets/licenses/. The app as a whole is GPL-3.0: the core is GPL-2.0-or-later, but it includes
 * libkirk, which is GPL-3.0-or-later. GPL section 6: the complete corresponding source, including
 * the core as we build it (pspcore/) and our changes to it, is offered via [SOURCE_REPOSITORY].
 */
object OpenSourceLicenses {
    /** Public repository with this app's complete source (publish before release). */
    const val SOURCE_REPOSITORY = "https://github.com/quillandcell-commits/portable-den"
    const val CORE_UPSTREAM = "https://github.com/hrydgard/ppsspp"
    const val CORE_TAG = "v2.0.1"

    /** Releases are tagged v<versionName> in [SOURCE_REPOSITORY]. */
    /** The exact source of this build: Lite builds are tagged lite-<version>, the full edition v<version>. */
    fun sourceForVersion(versionName: String) =
        "$SOURCE_REPOSITORY/tree/" + (if (com.quillandcell.portableden.BuildConfig.LITE) "lite-" else "v") + versionName

    data class Component(
        val name: String,
        val license: String,
        val url: String,
        val note: String,
        val licenseAsset: String,
    )

    val components = listOf(
        Component(
            name = "PPSSPP",
            license = "GNU GPL v2 or later",
            url = "$CORE_UPSTREAM/tree/$CORE_TAG",
            note = "The emulation core, by Henrik Rydgård and the PPSSPP contributors. Built from release $CORE_TAG " +
                "with the small changes listed in pspcore/CORE_CHANGES.md. Portable Den is a separate app and " +
                "isn't affiliated with or endorsed by the PPSSPP project. Official site: ppsspp.org.",
            licenseAsset = "licenses/PPSSPP-LICENSE.txt",
        ),
        Component(
            name = "libkirk",
            license = "GNU GPL v3 or later",
            url = "$CORE_UPSTREAM/tree/$CORE_TAG/ext/libkirk",
            note = "Part of the core, by Draan and others. Because of it, Portable Den as a whole is under the GPL v3.",
            licenseAsset = "licenses/GPL-3.0.txt",
        ),
        Component(
            name = "FFmpeg",
            license = "GNU LGPL v2.1 or later",
            url = "https://ffmpeg.org",
            note = "Video and audio decoding inside the core. Source and build files are in our repository.",
            licenseAsset = "licenses/LGPL-2.1.txt",
        ),
        Component(
            name = "Other parts of the core",
            license = "BSD, MIT, Apache 2.0, zlib and others",
            url = "$CORE_UPSTREAM/tree/$CORE_TAG/ext",
            note = "glslang, SPIRV-Cross, libchdr, zstd, zlib, FreeType, libpng, libzip, snappy, rcheevos, armips and more: " +
                "copyright and license notices for each.",
            licenseAsset = "licenses/core-NOTICES.txt",
        ),
        Component(
            name = "Oboe",
            license = "Apache License 2.0",
            url = "https://github.com/google/oboe",
            note = "Low-latency audio output.",
            licenseAsset = "licenses/Apache-2.0.txt",
        ),
        Component(
            name = "Apache Commons Compress, XZ for Java",
            license = "Apache License 2.0, BSD Zero Clause",
            url = "https://commons.apache.org/proper/commons-compress/",
            note = "Opens .zip and .7z files.",
            licenseAsset = "licenses/Apache-2.0.txt",
        ),
        Component(
            name = "libretro-database",
            license = "Creative Commons Attribution-ShareAlike 4.0",
            url = "https://github.com/libretro/libretro-database",
            note = "Game names and disc IDs (from the Redump list), shortened by us to pair games with box art names. " +
                "The optional box art is downloaded from the libretro-thumbnails collection; none is included in the app.",
            licenseAsset = "licenses/CC-BY-SA-4.0.txt",
        ),
        Component(
            name = "AndroidX, Jetpack Compose, Room, Kotlin",
            license = "Apache License 2.0",
            url = "https://developer.android.com/jetpack/androidx",
            note = "Android app framework libraries.",
            licenseAsset = "licenses/Apache-2.0.txt",
        ),
    )
}

# Portable Den

A handheld-console emulator for Android by Quill and Cell LLC. It plays disc images and homebrew that you
already own (.iso, .cso, .zso, .chd, .pbp, .elf, .prx, also inside .zip and .7z). No games or system files are included.
The app has no ads, no tracking and no accounts. It uses the internet only for optional cover art.

The emulation core is [PPSSPP](https://www.ppsspp.org) 2.0.1 by Henrik Rydgård and contributors, used
through its libretro interface with the small changes listed in `pspcore/CORE_CHANGES.md`. Portable Den is a
separate app and is not affiliated with or endorsed by the PPSSPP project or any console maker.

## Layout
| Folder | What it is |
|---|---|
| `app` | The Android app (Kotlin, Jetpack Compose) |
| `emubridge` | Our libretro frontend: OpenGL ES, audio, file access, rewind (C++) |
| `pspcore` | The PPSSPP core source and its build |
| `tools/demos` | Source of six small original demo games |
| `tools/covers` | Builds the list that pairs disc IDs with box art names |
| `demo-games` | Those games, built in every file type the app opens |

## Build
Android Studio with SDK 37, NDK 28.2.13676358 and CMake 3.22.1. Open the folder and build `:app`, or run
`gradlew :app:assembleDebug`. A release build is signed only if `keystore.properties` exists
(see `keystore.properties.example`).

## License
GNU GPL v3 (`LICENSE`). Notices for the core and libraries are in `app/src/main/assets/licenses`.

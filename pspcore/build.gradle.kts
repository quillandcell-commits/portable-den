// :pspcore - builds libpspcore.so from the PPSSPP source in ppsspp/ (GPL-2.0-or-later), using
// upstream's own CMake project and its libretro target. No Kotlin/Java code lives here.
// Our changes to upstream are listed in CORE_CHANGES.md.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.quillandcell.portableden.core"
    compileSdk = 36
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        minSdk = 26
        ndk {
            // arm64 = every phone we target; x86_64 = Android Studio emulator.
            abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DLIBRETRO=ON", "-DANDROID=true", "-DANDROID_STL=c++_shared", "-DANDROID_PLATFORM=android-26",
                    "-DUSE_DISCORD=OFF", "-DUSE_MINIUPNPC=OFF", "-DHEADLESS=OFF", "-DUNITTEST=OFF",
                    // Always an optimised core: an -O0 emulator is unusable even for testing.
                    "-DCMAKE_BUILD_TYPE=RelWithDebInfo",
                )
                targets += "ppsspp_libretro"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("ppsspp/CMakeLists.txt")
            // Short folder: Windows object paths must stay under 260 characters.
            buildStagingDirectory = file("../.cx")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

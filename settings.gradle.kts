pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "PSP Emulator"
include(":app")        // Kotlin/Compose app (MVVM, Room, SAF)
include(":emubridge")  // our libretro frontend: JNI, EGL/GLES3, Oboe, file access
include(":pspcore")    // PPSSPP core (GPL-2.0-or-later)

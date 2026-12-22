plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
}

// Optional: -PbridgeBuild=name builds :emubridge into its own folder (when Windows keeps the old one locked).
providers.gradleProperty("bridgeBuild").orNull?.let { name ->
    project(":emubridge") { layout.buildDirectory = file("build/$name") }
}

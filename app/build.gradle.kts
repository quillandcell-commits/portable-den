import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Release signing comes from keystore.properties (git-ignored, next to settings.gradle.kts)
// or from environment variables. Passwords never live in the repo. Without them, the release
// build is simply left unsigned (so anyone can build the GPL source).
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
fun signingValue(key: String, env: String): String? =
    keystoreProps.getProperty(key)?.takeIf { it.isNotBlank() } ?: System.getenv(env)?.takeIf { it.isNotBlank() }

android {
    namespace = "com.quillandcell.portableden"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.quillandcell.portableden"
        minSdk = 26
        targetSdk = 36
        // Bump versionCode by 1 for every upload to Play; versionName is what players see.
        versionCode = 7
        versionName = "1.2.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // SHA-256 of the certificates the other edition may be signed with (Play app signing keys,
        // current, previous and quantum-ready, plus our upload key). Lite unlocks only for a Portable
        // Den signed with one of these, and Portable Den imports only from a Lite signed with one of these.
        buildConfigField("String", "FULL_CERTS", "\"C3C8C467F3BCE792D7C41EE594DE14ACFB41A741C33A3D1A3FC6AEF683596084,230EF26519B807C6147E9A66582A15B575D1FC53975424A7E9E8C30D4323BF69,F0EC231031951DB80CC7EB660E14BCF6E47344A170860ED44D7AD7235910E44E,1BD5D246160C8CA2F105992436D216B6F461A44CC0E1342AA6682EB083E755F4\"")
        // TODO when Lite is on Play: add its Play app signing certificate(s) from Play Console > App integrity.
        buildConfigField("String", "LITE_CERTS", "\"A2DCA5D91980635BDE425F50C6BCFCB386A9306B875A74D999DC495FB012382E,08B75880F1F3A96A03F4D4F46942D41A7637B952BF8637F1AD66EEDBB390B0B2,ABE57BC42EE5F6D7A416B7C93E243A7B03663C120DCCAAD56CEEB50AB3BA1641,9B9AAFFCF426BB9BB2BED694AE5B90C0ADCD6FB28040009EBB20E2868F621477\"")
        // Each instrumented test gets a fresh process (libretro cores are process-global).
        testInstrumentationRunnerArguments["clearPackageData"] = "true"
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        create("release") {
            signingValue("storeFile", "PORTABLEDEN_STORE_FILE")?.let { storeFile = file(it) }
            storePassword = signingValue("storePassword", "PORTABLEDEN_STORE_PASSWORD")
            keyAlias = signingValue("keyAlias", "PORTABLEDEN_KEY_ALIAS")
            keyPassword = signingValue("keyPassword", "PORTABLEDEN_KEY_PASSWORD")
        }
        // Portable Den Lite has its own upload key (D:\\Keys\\pocketdenlite.jks).
        create("lite") {
            signingValue("liteStoreFile", "PORTABLEDEN_LITE_STORE_FILE")?.let { storeFile = file(it) }
            storePassword = signingValue("liteStorePassword", "PORTABLEDEN_LITE_STORE_PASSWORD")
            keyAlias = signingValue("liteKeyAlias", "PORTABLEDEN_LITE_KEY_ALIAS")
            keyPassword = signingValue("liteKeyPassword", "PORTABLEDEN_LITE_KEY_PASSWORD")
        }
    }

    // Two editions from the same code, so every fix ships to both:
    //  full = Portable Den (paid), lite = Portable Den Lite (free; power features unlock when the
    //  paid app is installed on the same phone, see edition/Edition.kt).
    flavorDimensions += "edition"
    productFlavors {
        create("full") {
            dimension = "edition"
            isDefault = true
            buildConfigField("boolean", "LITE", "false")
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile?.isFile == true }
        }
        create("lite") {
            dimension = "edition"
            applicationIdSuffix = ".lite"
            // Lite's 1.2.2 needed a second upload (More from the Den order). Remove this line at the
            // next release and bump the shared versionCode above to 9 for both editions.
            versionCode = 8
            buildConfigField("boolean", "LITE", "true")
            signingConfig = signingConfigs.getByName("lite").takeIf { it.storeFile?.isFile == true }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signing is set per edition in productFlavors (a build type's own would win over it).
            // Native symbol tables in the bundle, so Play Console can symbolicate native crashes.
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        jniLibs {
            // Keep .so files page-aligned & uncompressed in the APK (fast load, 16 KB ready).
            useLegacyPackaging = false
        }
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(project(":emubridge"))
    // In-app review prompt: the full edition only. Lite ships no Google Play Core library (data/ReviewPrompt.kt is a stub there).
    "fullImplementation"("com.google.android.play:review:2.0.2")

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.documentfile)

    // .zip and .7z games, saves and texture packs (Apache-2.0) and LZMA decoding (0BSD)
    implementation(libs.commons.compress)
    implementation(libs.xz)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestUtil(libs.androidx.test.orchestrator)
}

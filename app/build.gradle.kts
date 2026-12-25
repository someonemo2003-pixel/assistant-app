plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val buildNumber = System.getenv("BUILD_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "com.myassistant.app"
    // The Edge extension ships inside Nova (assets/edge/...), so Nova can build and install new versions by itself.
    sourceSets.getByName("main").assets.directories += "../extensions"
    // Telegram's library (TDLib): downloaded by CI from the "tdlib-…" release that tdlib.yml builds from Telegram's source.
    sourceSets.getByName("main").java.directories += "tdlib/java"
    sourceSets.getByName("main").jniLibs.directories += "tdlib/libs"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.myassistant.app"
        minSdk = 33
        targetSdk = 35
        versionCode = buildNumber
        versionName = System.getenv("VERSION_NAME")?.removePrefix("v")?.ifBlank { null } ?: "0.1.$buildNumber"
        // SEC-04: encrypt the Telegram database (telegram/TdCrypto.kt). Off unless built with -PnovaTdlibEncrypt=true.
        buildConfigField("boolean", "TDLIB_ENCRYPT", (project.findProperty("novaTdlibEncrypt")?.toString() == "true").toString())
        // Honor 400 and almost all modern phones are 64-bit ARM; keeps the APK small.
        ndk { abiFilters += listOf("arm64-v8a") }
        // Nova's Telegram app id (my.telegram.org) comes only from the environment: CI passes the repo's TG_API_ID and
        // TG_API_HASH secrets. Unset (e.g. a local build) → 0 and "", and the Telegram shield asks for the user's own id.
        buildConfigField("int", "TG_API_ID", (System.getenv("TG_API_ID")?.toIntOrNull() ?: 0).toString())
        buildConfigField("String", "TG_API_HASH", "\"" + (System.getenv("TG_API_HASH")?.ifBlank { null } ?: "") + "\"")
    }

    // One fixed key so every new APK installs as an update (your memory and settings are kept).
    // The key is never in the repo: CI writes it from the repo's secrets (SIGNING_*). For a local build,
    // put the keystore at app/signing/assistant.keystore (ignored by git) and set the SIGNING_* passwords.
    fun env(name: String) = System.getenv(name)?.ifBlank { null }
    val keystore = env("SIGNING_KEYSTORE")?.let { file(it) } ?: file("signing/assistant.keystore").takeIf { it.exists() }
    val storePass = env("SIGNING_STORE_PASSWORD")
    val stable = keystore != null && storePass != null
    signingConfigs {
        if (stable) create("stable") {
            storeFile = keystore
            storePassword = storePass
            keyAlias = env("SIGNING_KEY_ALIAS") ?: "assistant"
            keyPassword = env("SIGNING_KEY_PASSWORD") ?: storePass
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (stable) signingConfig = signingConfigs.getByName("stable")
        }
        debug {
            if (stable) signingConfig = signingConfigs.getByName("stable")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Atlas' maps are already compressed, block by block.
    androidResources { noCompress += "atl" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        // Keep native libraries compressed in the APK (TDLib and ONNX Runtime are big): smaller download.
        jniLibs { useLegacyPackaging = true }
        resources {
            excludes += setOf("META-INF/NOTICE.md", "META-INF/LICENSE.md", "META-INF/NOTICE", "META-INF/LICENSE", "META-INF/DEPENDENCIES")
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true // the benchmark runs the real agent: Android's own calls do nothing there
        unitTests.all {
            // The module tests read these files: without this, a change in modules/ alone reuses the old test result.
            it.inputs.dir(rootProject.file("modules")).withPathSensitivity(PathSensitivity.RELATIVE)
            it.inputs.dir(rootProject.file("extensions")).withPathSensitivity(PathSensitivity.RELATIVE) // EdgeLinkTest
            it.systemProperty("gemmaDir", System.getenv("GEMMA_TEST_DIR") ?: "")
            it.testLogging {
                events("failed", "standard_out")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.foundation:foundation")
    // Real glass blur behind the top bar and the input bar.
    implementation("dev.chrisbanes.haze:haze:1.3.1")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.android.gms:play-services-auth:21.5.1")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")
    implementation("com.sun.mail:android-mail:1.6.7")
    implementation("com.sun.mail:android-activation:1.6.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    // Modules: sandboxed JavaScript engine (pure Java, runs interpreted on Android).
    implementation("org.mozilla:rhino:1.7.15")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.xerial:sqlite-jdbc:3.41.2.2") // a real SQLite for the benchmark's chat and memory
    // Desktop ONNX Runtime so CI can check the on-device model code on a normal computer.
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.22.0")
}

configurations.configureEach {
    if (name.endsWith("UnitTestRuntimeClasspath")) {
        exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android")
    }
}

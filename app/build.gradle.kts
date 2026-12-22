plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val buildNumber = System.getenv("BUILD_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "com.myassistant.app"
    // The Edge extension ships inside Nova (assets/edge/...), so Nova can build and install new versions by itself.
    sourceSets.getByName("main").assets.srcDir("../extensions")
    // Telegram's library (TDLib): downloaded by CI from the "tdlib-…" release that tdlib.yml builds from Telegram's source.
    sourceSets.getByName("main").java.srcDir("tdlib/java")
    sourceSets.getByName("main").jniLibs.srcDir("tdlib/libs")
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.myassistant.app"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = System.getenv("VERSION_NAME")?.removePrefix("v")?.ifBlank { null } ?: "0.1.$buildNumber"
        // "Nova Dev" (the dev build type below) turns these on/rename it; release and debug keep them as they were.
        buildConfigField("boolean", "DEV", "false")
        buildConfigField("String", "DEV_OPT_INS", "\"\"")
        // SEC-04: encrypt the Telegram database (telegram/TdCrypto.kt). Off unless built with -PnovaTdlibEncrypt=true.
        buildConfigField("boolean", "TDLIB_ENCRYPT", (project.findProperty("novaTdlibEncrypt")?.toString() == "true").toString())
        manifestPlaceholders["appLabel"] = "Nova"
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
        // Nova Dev: installs NEXT TO the real Nova (own package com.myassistant.app.dev, own data), signed with the
        // debug key, never updates itself and never acts as device owner. For trying changes on the owner's phone
        // without touching the installed Nova. Build: gradle :app:assembleDev (docs/NOVA-DEV.md).
        create("dev") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("boolean", "DEV", "true")
            // Integrations Nova Dev may use (core/DevIsolation.kt): -PnovaDevOptIns=browser,vpn,autoreply,telegram,background
            val optIns = (project.findProperty("novaDevOptIns") as String?).orEmpty().replace("\"", "")
            buildConfigField("String", "DEV_OPT_INS", "\"$optIns\"")
            manifestPlaceholders["appLabel"] = "Nova Dev"
            matchingFallbacks += listOf("debug")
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
    packaging {
        // Keep native libraries compressed in the APK (Firefox's engine is big): smaller download.
        jniLibs { useLegacyPackaging = true }
        resources {
            excludes += setOf("META-INF/NOTICE.md", "META-INF/LICENSE.md", "META-INF/NOTICE", "META-INF/LICENSE", "META-INF/DEPENDENCIES")
        }
    }
    testOptions {
        unitTests.all {
            // The module tests read these files: without this, a change in modules/ alone reuses the old test result.
            it.inputs.dir(rootProject.file("modules")).withPathSensitivity(PathSensitivity.RELATIVE)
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
    // Desktop ONNX Runtime so CI can check the on-device model code on a normal computer.
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.22.0")
}

configurations.configureEach {
    if (name.endsWith("UnitTestRuntimeClasspath")) {
        exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android")
    }
}

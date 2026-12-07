plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
android {
    namespace = "dev.maagent"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "dev.maagent"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "0.2.0-beta.1"
        testInstrumentationRunner = "dev.maagent.SmokeRunner"
    }
    // Reuse the reviewed gateway client inside a private activity in the single APK.
    sourceSets["main"].java.srcDir(rootProject.file("provider-companion/src/main/java"))
    buildFeatures { compose = true }
    providers.environmentVariable("MA_QA_KEYSTORE").orNull?.let { path ->
        signingConfigs.getByName("debug").storeFile = file(path)
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".qa"
            versionNameSuffix = "-internal"
            ndk {
                val qaAbi = providers.gradleProperty("maQaAbi").orElse("arm64-v8a").get()
                require(qaAbi in setOf("arm64-v8a", "x86_64"))
                abiFilters += qaAbi
            }
        }
        release {
            ndk { abiFilters += "arm64-v8a" } // Keep emulator ABIs in debug only.
            // No debug signing fallback or embedded signing material.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
ksp { arg("room.schemaLocation", file("schemas").absolutePath) }
dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.24.1")

    // Use the strict streaming reader for bounded MCP frames; no object reflection.
    implementation("com.google.code.gson:gson:2.11.0")
    // Single-threaded OCR with bundled Arabic and English models.
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.room:room-runtime:2.7.0")
    implementation("androidx.room:room-ktx:2.7.0")
    ksp("androidx.room:room-compiler:2.7.0")
    testImplementation("junit:junit:4.13.2")
}

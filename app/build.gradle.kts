plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
android {
    namespace = "dev.maagent"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.maagent"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "dev.maagent.SmokeRunner"
    }
    buildFeatures { compose = true }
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
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
ksp { arg("room.schemaLocation", file("schemas").absolutePath) }
dependencies {
    // Use the strict streaming reader for bounded MCP frames; no object reflection.
    implementation("com.google.code.gson:gson:2.11.0")
    // Bundled Latin recognizer; no model download is needed at runtime.
    implementation("com.google.mlkit:text-recognition:16.0.1")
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

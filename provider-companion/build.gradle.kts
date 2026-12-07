plugins { id("com.android.application") }
android {
    namespace = "dev.maagent.provider"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "dev.maagent.provider"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "0.2.0-beta.1"
    }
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
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
 testImplementation("junit:junit:4.13.2") }

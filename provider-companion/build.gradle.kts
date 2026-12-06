plugins { id("com.android.application") }
android {
    namespace = "dev.maagent.provider"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.maagent.provider"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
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
dependencies { testImplementation("junit:junit:4.13.2") }

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.eeman.tvweb"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.eeman.tvweb.hoichoi"
        minSdk = 19
        targetSdk = 35
        versionCode = 2
        versionName = "1.1"
        // The site this launcher opens. Change it to wrap a different site.
        buildConfigField("String", "START_URL", "\"https://hoichoi.tv/\"")
    }

    buildFeatures { buildConfig = true }

    signingConfigs {
        getByName("debug") {
            // Old Android (< 7) only understands v1 (JAR) signatures.
            enableV1Signing = true
            enableV2Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed with the debug key so it can be sideloaded without a keystore.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

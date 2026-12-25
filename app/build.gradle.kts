plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.eeman.tvweb"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.eeman.tvweb.hoichoi"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        // The site this launcher opens. Change it to wrap a different site.
        buildConfigField("String", "START_URL", "\"https://hoichoi.tv/\"")
    }

    buildFeatures { buildConfig = true }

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

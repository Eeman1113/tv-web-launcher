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
        versionCode = 4
        versionName = "2.1"
        // The site this launcher opens. Change it to wrap a different site.
        buildConfigField("String", "START_URL", "\"https://hoichoi.tv/\"")
    }

    buildFeatures { buildConfig = true }

    // One permanent key (from CI secrets) so every build can update the installed app.
    // Without it, fall back to the local debug key (fine for trying things out).
    val keystore = System.getenv("KEYSTORE_FILE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        getByName("debug") {
            // Old Android (< 7) only understands v1 (JAR) signatures.
            enableV1Signing = true
            enableV2Signing = true
        }
        if (keystore != null) {
            create("release") {
                storeFile = keystore
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

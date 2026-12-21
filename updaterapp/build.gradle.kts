plugins {
    id("com.android.application")
}

android {
    namespace = "com.pockethub.updater"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pockethub.updater"
        minSdk = 21
        targetSdk = 34
        versionCode = 101
        versionName = "4.0.1"
        resourceConfigurations += listOf("zh", "zh-rCN", "en")
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("../app/pockethub.jks")
            storePassword = "focusflow2026"
            keyAlias = "focusflow"
            keyPassword = "focusflow2026"
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = false
            enableV4Signing = false
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core:1.13.1")
}

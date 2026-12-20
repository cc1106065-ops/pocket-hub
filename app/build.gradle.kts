plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.pockethub.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pockethub.app"
        minSdk = 24
        targetSdk = 34
        versionCode = 42
        versionName = "1.9.14"

        ndk {
            abiFilters += listOf("armeabi-v7a")
        }
        resourceConfigurations += listOf("zh", "zh-rCN", "en")
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("pockethub.jks")
            storePassword = "focusflow2026"
            keyAlias = "focusflow"
            keyPassword = "focusflow2026"
            enableV1Signing = true
            enableV2Signing = true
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

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.mozilla.geckoview:geckoview-armeabi-v7a:138.0.20250512124033")
}

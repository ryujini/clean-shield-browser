plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ryujini.cleanshieldbrowser"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ryujini.cleanshieldbrowser"
        minSdk = 29
        targetSdk = 34
        versionCode = 6
        versionName = "1.5.0"

        // Phones only: drop the x86 emulator copies of the ML Kit native libraries.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")

    // WebView 트래픽을 로컬 프록시(SNI 우회)로 보내기 위한 ProxyController.
    implementation("androidx.webkit:webkit:1.12.1")

    // Direct (mp4/webm) downloads with Referer/Cookie headers, and HLS playlist + segment fetching.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Key-free on-device translation: Google ML Kit (English/Japanese/... -> Korean).
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")
}

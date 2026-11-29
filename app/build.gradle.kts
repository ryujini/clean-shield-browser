plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// v1.7.0: 고정 서명 키.
// CI(GitHub Actions)가 secret 에서 풀어 놓은 keystore 경로를 SIGNING_KEY_FILE 로 넘겨 줍니다.
// 같은 키로 계속 서명하면 새 버전을 지우지 않고 덮어 설치할 수 있습니다.
val signingKeyFile: File? = System.getenv("SIGNING_KEY_FILE")
    ?.let { File(it) }
    ?.takeIf { it.isFile }
val hasSigningKey = signingKeyFile != null

android {
    namespace = "com.ryujini.cleanshieldbrowser"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ryujini.cleanshieldbrowser"
        minSdk = 29
        targetSdk = 34
        versionCode = 15
        versionName = "2.1.3"

        // v2.1.0: 지니 AI 가 쓰는 Google Gemini 키.
        // 저장소가 공개라 소스에 적지 않고, CI(GitHub Actions)의 secret 을 환경변수로 받아 넣습니다.
        // 키가 비어 있으면 앱은 예전처럼 무료 Pollinations 로 답합니다.
        buildConfigField(
            "String",
            "GEMINI_API_KEY",
            "\"" + (System.getenv("GEMINI_API_KEY") ?: "") + "\""
        )

        // Phones only: drop the x86 emulator copies of the ML Kit native libraries.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (hasSigningKey) {
            create("release") {
                storeFile = signingKeyFile
                storePassword = System.getenv("SIGNING_STORE_PASS")
                keyAlias = System.getenv("SIGNING_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASS")
                // 이 키는 PKCS12 형식입니다(확장자가 .jks 면 JKS).
                storeType = if (signingKeyFile!!.name.endsWith(".jks")) "JKS" else "PKCS12"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 키가 준비되지 않은 로컬 빌드에서는 예전처럼 debug 키로 서명합니다.
            signingConfig = if (hasSigningKey) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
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

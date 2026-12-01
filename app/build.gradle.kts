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
        // v2.2.3 (요구사항 1·2·3): 웹 전체화면 밝기·볼륨을 양쪽 30% 로 좁혀 가운데 40% 는
        // 페이지 스크롤로 넘김, 유튜브 광고 0초(재생 정보에서 광고 자리 제거 + 기존 건너뛰기),
        // 온디바이스 Qwen2.5-1.5B 모델의 전경 서비스 내려받기·지니메모 모델 공유.
        versionCode = 25
        versionName = "2.2.3"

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

    // v2.1.6: 재생 창 터치·제스처를 Robolectric 으로 검증합니다(요구사항 3).
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Robolectric 이 임시 파일·의존성 jar 를 쓸 수 있는 확실한 위치를 지정합니다.
            val tmp = layout.buildDirectory.dir("test-tmp").get().asFile.apply { mkdirs() }
            it.systemProperty("java.io.tmpdir", tmp.absolutePath)
            it.systemProperty("user.home", tmp.absolutePath)
            // v2.1.7: 이 개발 환경은 프로세스 수 한도가 낮아, 테스트 JVM 하나만 띄웁니다.
            it.maxHeapSize = "1024m"
            it.maxParallelForks = 1
            it.forkEvery = 0
        }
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

    // v2.1.6: 재생 창 터치·제스처 단위 테스트 (Robolectric 으로 실제 MotionEvent 를 보냅니다).
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.12.2")
    testImplementation("androidx.test:core-ktx:1.5.0")
}

// v2.2.2: 단위 테스트 여럿이 한꺼번에 뜨면 스레드를 많이 만들지 않도록 합니다.
// (스레드·프로세스 수가 빡빡한 환경에서도 테스트 JVM 이 뜨게 합니다. CI 동작은 같습니다.)
tasks.withType<Test>().configureEach {
    maxHeapSize = "1024m"
    maxParallelForks = 1
    jvmArgs(
        "-XX:ActiveProcessorCount=1",
        "-XX:MaxMetaspaceSize=384m",
        "--add-opens=java.base/java.io=ALL-UNNAMED",
        "-Dfile.encoding=UTF-8"
    )
}

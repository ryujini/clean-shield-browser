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
        // v2.2.4 (요구사항 1·2·3): 새 버전을 앱이 직접 받아 두고 앱 안 알림창·완료 알림에서
        // 바로 설치 화면으로 잇는 업데이터(DownloadManager 제거), 작은 창(PiP)에서 브라우저 UI 를
        // 걷어내고 영상만 꽉 차게 보여 주며 홈으로 나가도 멈추지 않게 하는 수정, 유튜브
        // 광고가 깜빡이지 않도록 HTML 의 초기 재생 정보·첫 페인트 CSS 로 미리 걷어내는 수정.
        // v2.3.0: 공통(외부 인터넷 연결 허용·자동 업데이트 연동) + 지니브라우저 요구사항 24건.
        // 온디바이스 모델(Qwen2.5-1.5B)을 걷어 내고 AI 모델을 [1. 기본 / 2. 제미나이 API] 두 갈래로
        // 줄였으며, 플레이어·전체화면·다운로드 탐색기·유튜브 광고를 함께 다듬었습니다.
        // v2.3.2: ① 앱 안 VPN 이 `연결 중…` 에서 멈추던 문제(VPNGate 의 AES-128-CBC·SHA1 협상
        // 실패 → 로컬 엔진 판 1.1.3-jini.1 + 20초 안전장치), ② VPN 을 끊어도 설정 창 글자가
        // 남던 문제, ③ 해외 서버 빠른 순 5곳(유튜브 뮤직 우회), ④ 티비몬 cross-origin 플레이어에
        // 두 번 톡 ×4(+40초) 실제 터치 전달, ⑤ 가로 진입 시 시네아 모드 검은 바탕·조상 스타일 해제,
        // ⑥ 작은 창(PiP) 꽉찬화면·꺼졌다 켜짐(스태킹 컨텍스트·onPause 타이밍).
        //
        // v2.3.1 (요구사항 24·1~6): 무료 VPN 을 **앱 안에서** 연결합니다. .ovpn 을 다른 OpenVPN 앱에
        // 넘기던 방식을 걷어 내고, 앱에 넣은 OpenVPN 3 엔진(libovpn3)이 VpnService 위에서 직접
        // 터널을 열며, 화면은 엔진이 알려 준 실제 상태와 바뀐 주소를 보여 줍니다.
        // v2.3.3: ① VPN 을 끄면 열쇠 아이콘이 남고 폰 인터넷이 먹통 되던 치명적 버그 수정
        // (connection 이 null 이어도 새로 바인드해 stop() → 내려갈 때까지 기다린 뒤 정리,
        //  실제 기기 상태를 보고 꺼짐/실패를 가름), ② 서버 목록 UI 를 걷어 내고 앱이 가장 빠른
        //  해외 서버를 스스로 고르게 함(접속자 수 반영 · 35초마다 실측 속도 · 느려지면 자동 교체 ·
        //  10분 쿨다운 블랙리스트), ③ 유튜브/웹 동영상 작은 창(PiP) 기능을 남김없이 제거,
        //  ④ 유튜브 광고 차단 스위치가 꺼져 있으면 광고 건너뛰기·숨김 스크립트를 넣지 않음,
        //  ⑤ 돌려서 전체화면에서 사이트가 거절하면 시네아 모드로 대신 띄우지 않음.
        //
        // v2.3.4 (사용자 실기기 오류 2건 + 지시 2건):
        //  ① shouldInterceptRequest(Chromium 백그라운드 스레드)에서 WebView.getUrl() 을 불러
        //    Android 17 에서 죽던 크래시 — 주소 사본(volatile)만 읽도록 고쳤습니다.
        //  ② 유튜브·OTT 에서 WebView 상태(WEBVIEW_CHROMIUM_STATE)가 700KB 를 넘어
        //    TransactionTooLargeException 으로 죽던 크래시 — 상태가 크면 걷어 내고 주소로 다시 엽니다.
        //  ③ 세로 모드 영상 플로팅 바(전체 화면·꽉 찬 화면·내장 플레이어·다운로드·닫기).
        //  ④ 유튜브 광고 차단을 HTML 재작성 대신 문서 시작(0ms) 스크립트로 바꿔, 광고가 1~2초
        //    멈춰 선 화면 없이 바로 본 영상이 시작되게 했습니다(스위치가 꺼지면 아무것도 건드리지 않음).
        //
        // v2.3.5 (요구사항 #7987·#8014·#8024):
        //  ① 새 방식의 유튜브 PiP — 문서 시작(0ms)부터 visibilityState 방어, PiP 동안 재생 중인
        //    <video> 만 화면에 꽉 차게 키우는 CSS(세로 모드에서 홈으로 나가도 영상만 꽉 참),
        //    진입 중 웹뷰 정지 방지, 영상 비율로 창 모양 맞춤, 나올 때 씌운 클래스만 제거.
        //  ② 세로 영상 플로팅 바 다섯 단추 정밀 점검 — 맨 위로 올려 터치가 가리지 않게,
        //    ⛶ 는 페이지의 전체화면 단추 자리에 실제 손가락 터치를 보내고, ▶·⬇ 는 주소를
        //    못 잡았을 때 조용히 닫히지 않고 이유를 알려 줍니다.
        versionCode = 33
        versionName = "2.3.5"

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

    // v2.3.1 (요구사항 1·2): 앱 안에서 도는 OpenVPN 엔진.
    // OpenVPN 3 코어(libovpn3.so, arm64-v8a·armeabi-v7a 사전 빌드)와 VpnService 서비스를 담은
    // Apache-2.0 라이브러리입니다. v2.3.0 이 GPL(ics-openvpn) 때문에 미뤄 두었던 "앱 안 터널"을
    // 이 라이브러리로 엽니다. 라이브러리의 매니페스트가 VpnService(BIND_VPN_SERVICE)를 선언하며
    // 앱 매니페스트로 합쳐집니다.
    //
    // v2.3.2 (VPN 수정 1): 원본 1.1.3 은 ClientAPI_Config 에서
    // `setEnableLegacyAlgorithms(false)` 로 못 박고 `setEnableNonPreferredDCAlgorithms` 를
    // 아예 부르지 않아, VPNGate 공개 서버가 쓰는 `AES-128-CBC`·`SHA1` 협상이 실패하고
    // CONNECTING 에서 멈췄습니다. 그 두 깃발을 켠 판(`1.1.3-jini.1`)을 `local-maven` 에 둡니다.
    // (고친 파일·재현 방법: tools/openvpn-legacy/)
    implementation("io.github.tim06:openvpn:1.1.3-jini.1")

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

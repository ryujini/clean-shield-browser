# 지니브라우저 (구 클린 브라우저)

광고·팝업·강제 이동을 막고, 영상은 내려받고, 페이지는 한 번에 한국어로 바꾸는 안드로이드 브라우저입니다.

## v2.3.5 새 소식 (새 유튜브 작은 창 + 세로 영상 바 다섯 단추)

버전: `versionCode = 33`, `versionName = "2.3.5"` — v2.3.4 위에 덮어 설치할 수 있습니다.
같은 고정 서명 키(`4ef69447…`, `CN=Jini Apps`)로 서명했습니다.

1. **새로운 방식의 유튜브 작은 창(PiP)**
   - **문서 시작(0ms)부터 visibilityState 방어** — `document.hidden`·`visibilityState`·
     `visibilitychange`·`pagehide`·`blur` 를 문서가 만들어지는 순간부터 잠급니다(`YOUTUBE_VISIBLE_LOCK`).
     PiP·배경 재생 스위치가 꺼져 있으면 잠그지 않아 평소 유튜브는 그대로입니다.
   - **영상만 화면에 꽉 차게** — PiP 에 들어가는 동안 재생 중인 `<video>`(유튜브는 `.html5-video-player`
     상자)에 클래스 하나만 붙여 `position:fixed; inset:0; width:100vw; height:100vh; z-index:최상`
     으로 키웁니다. 세로 모드에서 바로 홈으로 나가도 작은 창에는 유튜브 영상만 꽉 차고
     상단 바·추천 목록은 함께 줄지 않습니다.
   - **나올 때는 씌운 클래스만 제거** — 댓글·추천 목록이 있던 원래 유튜브 화면으로 그대로 돌아옵니다.
   - **진입 중 정지 방지** — PiP 동안에는 `webView.onPause()`/`pauseTimers()` 를 부르지 않고,
     진입을 청한 시각을 미리 적어 `onPause` 가 먼저 와도 웹뷰를 재우지 않습니다. 멈춰 있으면 재생을 밀어 줍니다.
   - **영상 비율** — `videoWidth`·`videoHeight` 로 `setAspectRatio` 를 맞춰 세로 영상은 세로로 긴 창이 됩니다.
   - 설정의 `동영상 작은 창(PiP)` 이 꺼져 있으면 예전처럼 절대 진입하지 않습니다.
2. **세로 영상 플로팅 바 다섯 단추 정밀 점검**
   - **터치** — 보일 때마다 `bringToFront()` 로 맨 위에 올려, 새 탭이 바를 덮어 단추가 안 눌리던 문제를 고쳤습니다.
   - **⛶ 전체 화면** — JS `requestFullscreen()` 은 손짓이 없어 거절됩니다. 이제 페이지에서 전체화면
     단추 자리를 찾아 **진짜 손가락 터치(DOWN→UP)** 를 보냅니다. 컨트롤이 숨었으면 마우스 움직임으로
     띄워 보고, 그래도 안 되면 영상을 톡 쳐 띄운 뒤(멈췄으면 되살림) 다시 칩니다. 끝내 안 되면
     꽉 찬 화면으로 대신 보여 주고 그 사실을 알려 줍니다.
   - **🎬 꽉 찬 화면** — 영상을 못 찾았을 때 조용히 끝나던 것을 이유를 알려 주고 바를 되살립니다.
   - **▶ 내장 플레이어 · ⬇ 다운로드** — 주소를 아직 못 잡았으면 흐리게 두되 누르면 이유를 토스트로
     알려 주고 한 번 더 찾아봅니다(예전에는 아무 말 없이 바만 닫혔습니다).
   - **✕ 닫기** — 그 영상에서는 다시 뜨지 않습니다(그대로).

## v2.3.2 새 소식 (VPN 엔진·목록·끊기 + 티비몬 건너뛰기 + 가로·PiP)

버전: `versionCode = 30`, `versionName = "2.3.2"` — v2.3.1 위에 덮어 설치할 수 있습니다.
같은 고정 서명 키(`4ef69447…`, `CN=Jini Apps`)로 서명했습니다.

1. **VPN 이 `연결 중…` 에서 멈추고 인터넷이 막히던 문제** — VPNGate 공개 서버(SoftEther)는
   `cipher AES-128-CBC`·`auth SHA1` 로 협상하는데, 쓰던 OpenVPN 3 라이브러리(1.1.3)는
   `enableLegacyAlgorithms=false` 로 못 박혀 있고 `enableNonPreferredDCAlgorithms` 를 아예
   부르지 않아 **AEAD 암호만** 허용했습니다 → 협상 실패 → `CONNECTING` 고정 → VpnService 가
   잡은 터널로 트래픽이 들어가 먹통. 원본 소스에서 그 두 깃발을 켠 판(`1.1.3-jini.1`, Apache-2.0,
   `local-maven/`)으로 바꿨습니다. 만드는 방법은 `tools/openvpn-legacy/README.md`.
   더해 **20초 안에 붙지 않으면 스스로 끊고 실패 사유를 보여 줍니다**(무한 `연결 중…`·인터넷 먹통 방지).
2. **VPN 을 끊어도 설정 창 글자가 `연결 중…` 으로 남던 문제** — 엔진이 끊긴 뒤 보내는
   `IDLE`/`READYFORCONNECT` 콜백을 `CONNECTING` 으로 덮어쓰던 것을, `켜 둔 값이 false` 면
   어떤 콜백이 와도 `꺼짐` 으로 두게 고쳤습니다. 설정 창이 열려 있는 동안에도 그 줄을 실시간으로 갱신합니다.
3. **해외 서버 빠른 순 5곳** — 한국 IP 에서 막히는 `music.youtube.com` 을 우회하려고 해외 IP 를
   고를 수 있게, 목록에서 한국(KR) 서버를 빼고 점수·지연 순 5곳만 보여 줍니다. 기본 연결도
   해외 서버 중 가장 빠른 곳으로 잡고, **🔄 서버 목록 다시 받기** 로 끊긴 뒤에도 다시 고를 수 있습니다.
4. **티비몬 `오프닝 건너뛰기` 가 실제로 +40초** — cross-origin iframe 안 플레이어는 방향키를
   무시했습니다. 사용자가 확인한 **오른쪽 화면 두 번 톡(+10초)** 을 실제 `MotionEvent` 로 4회
   (`customView` 에 직접) 보내 +40초를 만듭니다(`FullscreenSkipTap`).
5. **가로 진입·광고 직후 시네아 모드** — 노치 자리 흰 띠를 없애려 화면 바탕(창·루트·영상 칸)을
   검게 칠하고 컷아웃 모드를 `shortEdges` 로, 영상 조상의 `transform`·`overflow`·`contain`·`z-index`
   를 풀어 화면을 꽉 채웁니다. 유튜브 광고가 재생 중이면 광고를 키우지 않고 본 영상이 시작된
   뒤(최대 8초) 다시 시도합니다. `✕` 단추는 유튜브 `⋮` 아래(56dp)로 내리고 배경을 진하게 했습니다.
6. **작은 창(PiP) 꽉찬화면·꺼졌다 켜짐** — 조상의 `z-index`·`isolation`·`opacity` 까지 풀고
   body/html 을 임시로 검게·스크롤 차단하며, 전체화면에서도 배율·이동을 1f/0f 로 맞춰 꽉 채웁니다.
   Android 12+ 자동 PiP 에서 `onPause()` 가 먼저 오는 경우에도 페이지에 PiP 를 알리고 WebView
   타이머를 살려 유튜브가 스스로 멈추지 않게 했습니다. 감시는 1초→2초로 줄이고 스타일을 매번
   되돌렸다 걸지 않아 깜빡임이 없습니다.

## v2.3.0 새 소식 (공통 2건 + 지니브라우저 24건)

이번 판은 **모든 지니 앱 공통 2건**과 **지니브라우저 전용 24건**을 함께 담았습니다.
버전: `versionCode = 28`, `versionName = "2.3.0"` — v2.2.5 위에 덮어 설치할 수 있습니다.
같은 고정 서명 키(`9d42d778…`)로 서명했습니다.

### 공통 (모든 지니 앱)

- **🌐 외부 인터넷 연결 허용 (`NetGate`)** — 설정 맨 위에 스위치를 두었고 **기본값은 켜짐**입니다.
  - 끄면 웹페이지·검색·이미지·영상 주소, 새 버전 확인·미리 받기, AI 채팅·요약·Edge 음성, 내려받기, VPN 이 **모두 멈춥니다**.
  - 웹 요청은 `shouldInterceptRequest` 한 곳에서 막고, 주소창 이동·새 탭·즐겨찾기 칸도 같은 규칙(`NetGate.canOpenWeb`)을 봅니다.
  - 끄는 순간 하던 내려받기(`DownloadService.stopAll`)·미리 받던 APK(`UpdateDownloadService.cancel`)·VPN 연결이 함께 멈춥니다.
  - 대신 **이미 받아 둔 파일**(다운로드 탐색기·내장 플레이어)·설정·즐겨찾기·첫 화면은 그대로 됩니다.
  - 꺼져 있을 때 페이지를 열면 앱 안 안내 화면(“외부 인터넷 연결이 꺼져 있어요 … 받아 둔 파일은 그대로 볼 수 있어요”)을 보여 줍니다.
- **🔄 앱을 켜면 새 버전 확인 → 다 받으면 설치 알림** — `Updater.autoCheck` 가 토글이 켜져 있을 때만 돕니다.
  기존 `ForegroundService(dataSync) + FileProvider(cacheDir/updates)` 직접 설치 방식과 그대로 연동되고, 알림을 누르면 앱 안 [업데이트] 창이 열립니다.

### 지니브라우저 24건

1. **✨ AI 모델 [1. 기본 / 2. 제미나이 API] · 온디바이스 모델 제거** (`AiSettings`)
   - `JiniModel`·`ModelDownloadService`·`ModelShareProvider`·설정의 `🧠 온디바이스 모델`·모델 테스트를 전부 걷어 냈습니다.
   - 제미나이 API 는 **설정에 넣은 내 키 → 없으면 앱에 심은 개발자 키(`BuildConfig.GEMINI_API_KEY`)** 순서로 씁니다.
   - “키가 없습니다”로 막히지 않고, 키를 넣는 자리(🛡 설정 → ✨ AI 모델 → 🔑 내 Gemini API 키)를 알려 줍니다.
2. **유튜브 대기열 항목을 눌러도 하얀 화면만 나오던 문제** — 원인 두 가지를 고쳤습니다.
   ① 대기열로 넘어갈 때 앱이 대신 고친 HTML 이 유튜브 첫 화면 스크립트와 어긋나 생기던 하얀 화면 → **그 이동 한 번은 HTML 손질을 건너뜁니다**(`skipYtRewriteOnce`).
   ② 광고 제거 훅이 `responseType='json'` 인 XHR 에 **문자열**을 돌려주어 유튜브가 객체를 기대하다 멈추던 문제 → 원래 형식(객체)으로 돌려줍니다.
   여기에 더해, 2.5초 뒤에도 영상 요소도 글도 없는 하얀 화면이면 손질을 끄고 **한 번 다시 불러옵니다**.
3. **하단 내비게이션 바 아이콘이 안 보이던 문제** — 밝은 테마에서 흰 아이콘이 연한 바 위에 그려졌습니다. `isAppearanceLightNavigationBars`(상태바 포함)를 테마에 맞춰 켜고, 자동 대비 음영을 끕니다(`applySystemBars`). 전체화면·재생 창을 나올 때도 같은 색으로 되돌립니다.
4. **주소창을 누르면 즐겨찾기가 뭉개져 두 줄로 나오던 문제** — 즐겨찾기 칸을 **4등분 고정 격자**로 다시 그렸습니다. 칸 높이 34dp, 한 줄만, 마지막 줄은 빈 칸으로 메워 폭을 맞추고, 많아지면 카드 안에서 스크롤합니다.
5. **주소창 이동은 새 탭에서** — 실제 페이지를 보던 중이면 덮어쓰지 않고 새 탭으로 열고, 첫 화면에서만 그 탭을 씁니다.
6. **가로로 돌리면 자동 전체화면** — 영상 → 유튜브 플레이어 상자(`.html5-video-player`) → 문서 순서로 전체화면을 청하고, 0.35초 안에 안 열리면 영상만 크게 보는 방식으로 바로 넘어갑니다. 세로로 돌리면 웹 화면으로 돌아옵니다.
7. **전체화면에서 홈 → 작은 창(PiP)**: 영상이 멈추던 문제 — PiP 동안 1초마다 페이지에 재생을 다시 밀어 주고(`Scripts.RESUME_VIDEO`), 작은 창에서는 손짓을 잡지 않아 창을 눌러 조작할 수 있게 했습니다.
8. **유튜브 광고 제거 강화** — 재생 정보 응답(`/youtubei/v1/player`)의 `adPlacements`·`playerAds`·`adSlots`·`adBreakHeartbeatParams` 를 HTML 단계·fetch·XHR·`ytInitialPlayerResponse`·`ytInitialData` 에서 모두 지우고, 광고가 떠 있으면 길이를 끝까지 밀어 바로 본 영상으로 넘깁니다. 광고 오버레이 CSS 는 첫 페인트 전에 심습니다.
9. **동영상이 아닌 파일은 폰의 공용 Download 폴더로** — 영상은 앱 보관함(비공개) 그대로, 음원·압축·문서·이미지는 `Download/` 에 저장해 폰 파일 탐색기·음악 앱에서 바로 보입니다. 알림 문구도 “폰의 Download 폴더에 저장했어요”.
10. **내장 플레이어가 처음부터 화면에 맞게 크게** — 열자마자 “꽉찬화면” 배율로 시작합니다(두 손가락으로 원본까지 줄일 수 있음).
11. **다운로드 ⋮ 메뉴 정리** — 글자를 짧게(열기·공유·폰으로 내보내기·이동·이름 바꾸기·잠그기·삭제) 줄이고, 모든 줄을 같은 크기·같은 높이로 맞췄습니다. 긴 파일 이름은 가운데를 줄입니다.
12. **핀치 중 영상이 아래로 밀리던 문제** — 꽉찬화면 이하에서는 끌어 옮기지 않고, 배율이 그 아래로 내려오면 이동값을 0으로 되돌립니다.
13. **전체화면 ↔ 꽉찬화면 전환 연출** — 문구 배지를 1.6초 남기고, 영상 테두리를 따라 **흰 빛이 한 바퀴 도는** 효과(`LightningBorder`)를 넣었습니다.
14. **밝기·볼륨 세로 막대** — 전체화면 왼쪽 끝 = ☀️ 밝기, 오른쪽 끝 = 🔊 볼륨 게이지(`EdgeGauge`). 가운데 HUD 글자는 없앴습니다.
15. **🔴 녹화 단추는 컨트롤이 나올 때만** — 평소에는 숨기고, 영상을 톡 눌렀을 때 3초간 보입니다.
16. **최대 확대 8배 → 5배** (`PinchZoom.MAX_SCALE`).
17. **플레이어 컨트롤 크기·간격 통일** — 재생·±10초·배속·시간 글자의 크기와 여백을 한 가지로 맞췄습니다.
18. **내장 플레이어 PiP** — 작은 창에서는 검은 띠 없이 영상이 창을 꽉 채우고, 돌아오면 원래 맞춤으로 되돌립니다.
19. **녹화 3초 카운트다운** — 3·2·1 을 띄운 뒤, 글자가 **완전히 사라진 다음**(+220ms) 녹화를 시작해 안내 문구가 영상에 찍히지 않습니다.
20. **조작이 없으면 컨트롤 자동 숨김** — 재생 중 3.5초 뒤 위·아래 바가 스르르 사라지고, 화면을 만지면 다시 나옵니다(일시정지·PiP·녹화 중에는 유지).
21. **영상 다운로드 목록에 긴 주소 대신 스트림 종류·페이지 제목만**.
22. **다운로드 탐색기 개편** — 머리를 세 줄(경로 / 하는 일 / 보관함 탭)로 정리하고, 붙임 단추 모양 탭·높이 94% 창으로 넓혔습니다.
23. **하단 툴바 통일** — ◀ ▶ ↻ ⌂ ★ 는 같은 크기·같은 색, 🌐한·EN·🔊 는 작은 활자로 한 가지 규칙.
24. **🌐 무료 VPN (VPNGate)** — 목록을 실제로 받아 점수·지연으로 **가장 빠른 서버**를 고르고(`VpnGate.fastest`), 지연이 220ms 를 넘거나 서버가 사라지면 자동으로 바꿀 서버를 판단합니다(`shouldSwitchTo`). 고른 서버의 `.ovpn` 설정을 만들어 폰의 OpenVPN 앱으로 넘깁니다.
    - **정직한 한계**: 안드로이드 `VpnService` 는 앱이 직접 IP 패킷을 다루는 터널만 만들 수 있어, VPNGate 의 OpenVPN/L2TP/SSTP 를 그대로 말하지 못합니다. 앱 안에서 자동 연결까지 하려면 OpenVPN 엔진(ics-openvpn, GPL)을 넣어야 하는데, 공개 저장소인 이 앱의 라이선스가 GPL 로 바뀌는 일이라 임의로 넣지 않았습니다. 그래서 **앱이 “연결됨”이라고 거짓말하지 않습니다** — 설정을 만들어 OpenVPN 앱/폰 VPN 설정으로 넘기는 데까지가 이번 판의 범위입니다.

### 검증

- `gradle testReleaseUnitTest` — **187개 전부 통과** (새로 `VpnGateCsvTest` 9 · `NetGateAndAiSettingsTest` 7, `PinchZoom`/`PlayerBox` 는 5배 규칙으로 갱신).
- 릴리스 APK: `jini-browser-v2.3.0.apk` · 서명 SHA-256 `9d42d778abe85ca208d67faa2272cde2e5e1a4a376ecf0e766eb4522a52898d8` · versionCode 28.

## v2.2.1 새 소식 (목록 열 때 앱이 꺼지던 진짜 원인 수정 · 크롬으로 새던 다운로드 목록 · 요정 녹색 아이콘)

v2.2.0 을 실제로 써 보니 **다운로드 목록을 열면 앱이 꺼지는** 일이 남아 있었고, 아이콘은 아직 핑크였습니다. 이번 판에서 셋을 고쳤습니다.

- **💥 목록이 꺼지던 진짜 원인 (NullPointerException)** — `MainActivity`
  - `TextView(this).apply { … }` 안에서 `handler` 라고만 쓰면 액티비티의 핸들러가 아니라 **그 뷰의 `View.getHandler()`** 가 잡힙니다. `closeAllModals()` 로 창을 닫아 뷰가 화면에서 떨어져 나가면 그 값이 `null` 이 되어, `📁 다운로드 목록 열기` 를 누를 때 `NullPointerException` 으로 앱이 꺼졌습니다(오류 기록 `MainActivity.kt:5038`).
  - 설정 창(4562행) · 영상 다운로드 창(5038행) · 탭 격자의 `✕`(1704행) 세 곳을 `this@MainActivity.handler` 로 바꿨습니다. `MainActivity` 전체와 다른 파일(`VideoPlayerDialog` · `AiChatDialog` · `FocusRecording` 등)의 같은 모양도 전부 확인해, 뷰 블록 안에서 `handler` 를 쓰는 곳이 더 없다는 것을 테스트로 고정했습니다.
- **🌐 '다운로드 목록 열기'가 크롬으로 가던 문제** — `DownloadsFolder`, `DownloadService`
  - 예전에는 `DownloadManager.ACTION_VIEW_DOWNLOADS` 를 **맨 먼저** 보냈는데, 크롬도 그 신호를 받아 자기 다운로드 화면을 열었습니다. 이제 **파일 탐색기(DocumentsUI · 내 파일)를 먼저** 보내고, 크롬 같은 브라우저는 후보에서 빼며, 고른 앱에만(`setPackage`) 인텐트를 보냅니다. Android 11+ 에서도 탐색기를 찾을 수 있게 매니페스트에 `<queries>` 를 넣었습니다.
  - 다운로드 **완료 알림**을 누르면 크롬이 아니라 지니브라우저가 열리며, 앱 안 다운로드 목록이 바로 펼쳐집니다(`MainActivity.EXTRA_OPEN_DOWNLOADS` · `onNewIntent`).
- **🧚 설치 아이콘: 핑크 → 요정 녹색**
  - 런처 아이콘 그림(mipmap 5개 밀도 · `ic_launcher` · `ic_launcher_round` · `ic_launcher_foreground`)의 색만 **에메랄드 몸통 · 민트 날개**로 바꿨습니다. 모양과 안티에일리어싱은 그대로입니다(`tools/recolor_launcher_icon.py`).
  - 흰 바탕은 그대로라 홈 화면·설치 화면 어디서나 같은 모습입니다.
- 버전: `versionCode = 23`, `versionName = "2.2.1"` — v2.2.0 위에 덮어 설치할 수 있습니다.
- 자동 테스트: `gradle :app:testDebugUnitTest` **82개 전부 통과** (새로 13개: `DownloadsFolderV221` 5 · `LauncherIconV221` 6 · `VersionV221` 2 — 아이콘 핑크 잔여 0 · 초록 비율 98% 이상 · 뷰 블록 핸들러 재발 감시 포함).

## v2.2.0 새 소식 (v2.1.8 의 포커스 녹화·부드러운 전환을 되살리고, 목록이 꺼지던 원인을 막음)

v2.1.9 에서 되돌렸던 v2.1.8 의 기능을 다시 넣었습니다. 이번에는 **다운로드 목록을 열면 앱이 꺼지던 문제**를 코드로 막고 넣었습니다.

- **🛡 목록이 꺼지지 않게 고친 곳** (`DownloadsSheet`, `VideoFileCheck`, `PrivateStore`, `MainActivity`)
  - 첫 장면(썸네일)을 뽑기 전에 파일 모양을 싸게 확인합니다(`VideoFileCheck`). 화면 녹화가 도중에 끝나 **MP4 꼬리(`moov`)가 없는 파일**은 `MediaMetadataRetriever` 에 넘기지 않고 🎬 아이콘으로만 그립니다. 예전에는 그 해독기가 예외가 아니라 신호로 죽어 앱 전체가 사라졌습니다.
  - 파일이 없거나 1KB 보다 작은 경우도 건너뜁니다.
  - 썸네일 추출의 모든 단계(해독기 열기 → 첫 장면 → 정사각형 줄이기)를 `try/catch (Throwable)` 로 감싸고 `CrashLog.step(...)` 로 하던 일을 적습니다.
  - 목록 열기(`show`) · 다시 읽기(`reload`) · 그리기(`render`) 전체를 `try/catch` 로 감싸, 안에서 무슨 일이 생겨도 앱은 살아 있고 `CrashLog.record(...)` 로 기록만 남깁니다.
  - `PrivateStore` 의 폴더 만들기(`filesDir/archive`, `.../Recording`)를 예외 없이 넘어가게 했습니다.
  - 자동 검증: `VideoFileCheckTest` 7개 — 1KB 미만 · 없는 파일 · 꼬리에 `moov` 가 있는 완성본 · `moov` 없는 중단된 녹화 · 다른 형식 · 확장자 판별.
- **🔴 Aloha 스타일 포커스 녹화** (`FocusRecording` · `CropCapture` · `ScreenRecorder` · `VideoPlayerDialog`)
  - 🛡 설정의 `🔴 화면 녹화` 메뉴 대신, **웹 전체화면 오른쪽 위**와 **앱 안 재생 창 위쪽**의 `🔴` 로 바로 녹화합니다.
  - 녹화가 시작되면 화면 전체를 덮는 판이 모든 터치를 받아 탐색바·재생 단추·핀치를 잠그고 `⏹ 정지` 하나만 남깁니다. 3초 손대지 않으면 단추가 30% 로 흐려지고, 만지면 다시 선명해집니다.
  - 화면 전체가 아니라 **순수 영상 영역만 잘라** 앱 소리와 함께 MP4 로 담습니다(GL 이 안 되는 기기는 화면 전체로 자동 대체).
- **🔐 파일은 앱 비공개 보관함에** (`PrivateStore`)
  - 새로 받은 파일은 `filesDir/archive`, 화면 녹화는 `filesDir/archive/Recording` 에 들어가 갤러리·내 파일에 보이지 않습니다. 다운로드 탐색기 맨 위의 **`🔴 Recording` 폴더**에서 봅니다.
  - 다른 앱으로 보낼 때만 파일을 길게 눌러 **`📤 폰으로 내보내기`** — 공용 `Download/CleanShield` 에 사본을 만들고 원본은 그대로 둡니다.
- **🪟 팝업이 겹쳐 남지 않습니다** (`ModalStack`, `MainActivity.closeAllModals`)
  - 설정 · 영상 다운로드 · 목록 · 탭 격자 창을 한 곳에 모아 두고, `📁 다운로드 목록 열기` 에서 열려 있는 창을 전부 닫습니다.
- **✨ 화면 전환이 부드럽게** (`Pop`, `res/anim/jini_pop_out.xml`)
  - 모든 팝업이 220ms 동안 살짝 작은 데서 커지며 떠오르고(`Pop.appear`), 닫힐 때는 180ms 동안 흐려지며 조금 작아집니다(창 애니메이션 `JiniPopupExit`).
  - 전체화면 진입/종료, 재생 창, 지니 AI 창도 같은 움직임을 씁니다.
- **v2.1.9 의 기능은 그대로** — `CrashLog`(오류 기록 창 · `last_crash.txt` · `crashlogs/`), `FullscreenRotationGuard`(가로 → 세로 회전 시 웹 복귀), `🕒 최근영상` 이름표.
- 버전: `versionCode = 22`, `versionName = "2.2.0"` — v2.1.9 위에 덮어 설치할 수 있습니다.
- 자동 테스트: `gradle :app:testDebugUnitTest` **69개 전부 통과** (CrashLog 10 · PinchZoom 9 · PlayerBoxTouch 8 · FocusRecording 7 · PrivateStore 7 · VideoFileCheck 7 · FullscreenRotationGuard 6 · RangeDownloader 5 · ModalStack 4 · DownloadsSheet 3 · DownloadsSheetV218 3).

## v2.1.9 새 소식 (v2.1.7 로 되돌림 · 두 가지만 남김 · 오류 기록 파일)

- **↩️ v2.1.7 코드로 되돌렸습니다**
  - v2.1.8 에서 앱이 갑자기 꺼지던 문제 때문에, v2.1.8 의 큰 변경(개인 보관함 이동 · 포커스 녹화 · 창 닫기 정리 · 부드러운 전환)을 걷어 냈습니다.
  - 남은 기능은 하나씩 다시 확인합니다.
- **🔄 가로 전체화면 → 세로 회전 시 자동 웹 복귀** (`FullscreenRotationGuard` + `MainActivity`)
  - 가로로 보던 영상 전체화면에서 폰을 세로로 돌리면 0.5초 동안 세로가 유지될 때만 웹 화면으로 돌아옵니다. 처음부터 세로로 켠 영상은 튕기지 않습니다.
  - 자동 검증: `app/src/test/.../FullscreenRotationGuardTest.kt` 6개.
- **🕒 `최근영상` 이름표** (`DownloadsSheet`): 아이콘만 있던 `🕒` 단추에 `최근영상` 이름을 붙였습니다.
- **🛠 오류 기록을 파일로** (`CrashLog`)
  - 처리되지 않은 예외가 나면 시각 · 앱 버전 · 안드로이드 버전 · 스레드 이름 · 스택 전체를 `filesDir/last_crash.txt` 에 적고, `filesDir/crashlogs/crash-<시각>.txt` 에 최근 10개를 남깁니다.
  - 앱을 다시 켜면 그 기록을 창으로 보여 주며, `복사` 와 `파일로 저장`(Download/CleanShield 폴더에 txt) 으로 바로 보낼 수 있습니다.
  - 스택을 남기지 못하는 네이티브 오류를 대비해, 썸네일 추출처럼 위험한 일을 하는 동안 `filesDir/last_step.txt` 에 하던 일을 적어 둡니다.
  - 자동 검증: `app/src/test/.../CrashLogTest.kt` 10개.
- 버전: `versionCode = 21`, `versionName = "2.1.9"`. 자동 테스트 **41개 전부 통과** (`CrashLog` 10 · `FullscreenRotationGuard` 6 · `PinchZoom` 9 · `PlayerBoxTouch` 8 · `RangeDownloader` 5 · `DownloadsSheet` 3).

## v2.1.6 새 소식 (탭 유지 · 🕒 최근 본 영상 · 재생 창 터치 전면 수정)

- **🗂 앱을 껐다 켜도 탭이 그대로** (`MainActivity.saveTabSession` / `restoreTabSession`)
  - 열어 둔 탭의 주소·제목·고른 탭 번호를 `SharedPreferences`(`browser_tabs`)에 JSON 으로 적습니다. 탭 추가·닫기·전환, 페이지 로드, `onPause` 마다 저장합니다.
  - 앱을 완전히 껐다 켜거나 **새 버전 APK 를 덮어 설치한 뒤**(`savedInstanceState == null`)에도 그 탭들이 그대로 되살아납니다(최대 12개, 고른 탭 유지).
- **🕒 최근 본 영상** (`DownloadsSheet` + `DownloadLibrary.RecentVideos` + `MainActivity`)
  - 다운로드 탐색기 위쪽 헤더의 `🕒` 단추가 최근 본 영상 목록을 엽니다.
  - 앱 안 재생 창(`VideoPlayerDialog`)으로 본 영상(받은 파일 · `📱 폰 영상`)은 제목·URI·시청 시각을 남겨 **누르면 바로 다시 재생**합니다.
  - 웹 전체화면(`onShowCustomView`)으로 본 영상은 그 **페이지 제목·주소**를 남겨, 누르면 탐색기를 닫고 그 페이지로 갑니다.
  - **잠금 보관함에서 연 비밀 영상은 일반 최근 기록에 남기지 않습니다**(`recordRecent = false`). 길게 누르면 그 기록만 지웁니다.
- **👆 재생 창 터치·제스처 전면 복구** (`PlayerBox`)
  - 원인: `PlayerBox` 가 `isClickable` 이 아니고 `ACTION_DOWN` 을 소비하지 않아, 안드로이드가 상자를 손짓의 주인으로 잡지 않았습니다. 그래서 `ACTION_POINTER_DOWN`·`ACTION_MOVE` 가 오지 않고, 첫 터치가 뒤쪽 하단 바(`🔊` 등)로 새어 나갔습니다.
  - 이제 `isClickable = true`·`isFocusable = true` 이고 `dispatchTouchEvent` 가 **항상 true** 를 돌려줘 모든 터치를 이 화면에서 끝냅니다(자식 단추에는 먼저 넘겨 눌림 유지).
  - 두 손가락 확대·축소(1~8배)와 확대 중 이동(팬), 왼쪽 위아래 밝기 / 오른쪽 위아래 볼륨(퍼센트 HUD).
  - 한 번 탭(`onSingleTapConfirmed`) = 재생/멈춤 + HUD, **두 번 탭**(`onDoubleTap`) = 왼쪽 절반 `-10초` / 오른쪽 절반 `+10초` + 화면에 `-10초`·`+10초` 표시.
  - 자동 검증: `app/src/test/.../PlayerBoxTouchTest.kt` (Robolectric) 6개 통과 — 뒤쪽 뷰 터치 미전달, 핀치 확대, 좌/우 더블탭, 좌/우 세로 드래그, 한 번 탭 재생/정지, 재생 막대 위 탭 무시. v2.1.5 방식으로 되돌리면 4개가 실패해 회귀를 실제로 잡습니다.
- **🧹 영상을 열면 탐색기가 깔끔하게 닫힘**
  - 탐색기에서 영상·`📱 폰 영상`을 열면 목록 창이 즉시 닫히고(`DownloadsSheet.dismiss` → `onClosed`), 재생 창을 닫아도 뒤에 탐색기가 다시 뜨지 않습니다(📱 재생 후 목록을 다시 열던 동작 제거).
  - `📱` 로 고른 영상은 `takePersistableUriPermission` 으로 읽기 권한을 남겨, 🕒 에서 다시 열 수 있습니다.
- 버전: `versionCode = 18`, `versionName = "2.1.6"`. 고정 서명 키(`9d42d778…`)·`GEMINI_API_KEY`(CI secret) 그대로.

## v2.1.5 새 소식 (다운로드 탐색기 · 📱 폰 영상 · 오프닝 건너뛰기 정리)

- **🗂 다운로드 목록이 파일 탐색기가 됐습니다** (`DownloadsSheet`, `DownloadLibrary`)
  - 일반 보관함과 잠금 보관함을 위 탭으로 오가며 씁니다. **잠금 보관함은 열 때 4자리 비밀번호**를 묻고, 창을 닫으면 다시 잠깁니다.
  - ➕ 새 폴더 · 폴더 들어가기 · ⬆ 상위 폴더/경로(breadcrumb) 이동 · ✏️ 파일·폴더 이름 바꾸기 · 📁 다른 폴더로 옮기기 · 🗑️ 삭제 · 🔀 정렬(최신순/이름순/크기순)
  - 영상은 첫 장면 **썸네일**, 그 밖의 파일은 종류 아이콘과 함께 용량·날짜를 보여 줍니다.
  - 폴더는 실제 파일을 복사하지 않는 **갈피**(`DownloadLibrary`)입니다. DownloadManager 가 받은 파일도 폴더로 정리할 수 있고, 폴더를 지워도 안의 파일은 위 폴더로 올라갑니다(파일은 지우지 않음).
- **📱 폰에 있는 동영상 바로 재생**
  - 탐색기 위 `📱 폰 영상` 을 누르면 안드로이드 파일 선택기(`ACTION_OPEN_DOCUMENT`, `video/*`)가 열리고, 고른 동영상(`content://…`)이 **바로 앱 안 재생 창**에서 재생됩니다(8배 확대·PiP·오프닝 건너뛰기 그대로). 창을 닫으면 탐색기로 돌아옵니다.
  - `VideoPlayerDialog` 가 `File` 경로뿐 아니라 `content://` 주소도 `MediaPlayer.setDataSource` 로 열고, 제공자가 바로 못 열어 주면 앱 캐시로 한 번 복사해 재생합니다.
- **⏭️ `오프닝 건너뛰기` 를 확실하게 정리**
  - cross-origin `iframe` 플레이어(tvmon 등)처럼 `<video>` 시간을 읽을 수 없는 웹 영상에서는 **단추를 아예 띄우지 않습니다**(누르면 "영상을 못 찾았어요"만 뜨던 문제).
  - 시간을 읽을 수 있는 웹 `<video>` 와 앱 안 재생 창에서는 **재생 위치 0~180초일 때만, 영상 한 세션에 최초 1회만** 15초간 표시합니다. 15초가 지나거나 눌러서 사라진 뒤에는 일시정지·재개해도 다시 뜨지 않고, 3분을 넘긴 이어보기에서는 처음부터 뜨지 않습니다.
- 버전: `versionCode = 17`, `versionName = "2.1.5"`. 고정 서명 키(`9d42d778…`)·`GEMINI_API_KEY`(CI secret) 그대로.

## v2.1.4 새 소식 (웹 전체화면 작은 창 · 오프닝 건너뛰기 수정)

v2.1.3 에서 `jusocon29.com` SNI 우회는 성공했지만, **웹 전체화면**으로 드라마를 보다가 홈으로 나가면 **작은 창(PiP)이 뜨지 않고** `오프닝 건너뛰기` 단추도 뜨지 않았습니다. 원인은 ① 드라마 사이트는 `<video>` 가 **`<iframe>` 안**에 있어 `document.querySelector('video')` 가 `null` 을 돌려주어 `fullscreenVideoPlaying` 이 늘 `false` 였던 것, ② Android 12+ 제스처 내비게이션에서 `onUserLeaveHint()` 가 불리지 않으면 `enterPictureInPictureMode()` 를 부를 기회가 없었던 것입니다.

- **🪟 웹 전체화면 → 작은 창(PiP)이 확실하게**
  - `tryEnterPictureInPicture()`: `fullscreenHolder != null` 이면 `fullscreenVideoPlaying` 과 상관없이 **무조건 PiP 진입**. `VideoPlayerDialog.active` 도 `isPlaying()` **또는** `isOpen()` 이면 진입.
  - Android 12(API 31)+ 에서 `PictureInPictureParams.Builder.setAutoEnterEnabled(true)` 를 전체 화면 진입(`onShowCustomView`)·재생 시작(`VideoPlayerDialog`) 시 **미리 등록**하고, 전체 화면을 닫거나(`exitFullscreen`) 재생 창을 닫으면(`dismiss`) `setAutoEnterEnabled(false)` 로 해제합니다. 작은 창에서 돌아오면 다시 켜 둡니다.
  - 작은 창은 `onPause` 까지만 불리므로, `onPause` 에서 WebView 를 쉬게 하지 않도록 `inPip` 을 예외로 두어 영상이 멈추지 않습니다.
- **⏭️ `오프닝 건너뛰기` 가 드라마 사이트에서도**
  - `Scripts.CS_VIDEOS_JS` 를 새로 두고 `FULLSCREEN_VIDEO_STATE`·`SKIP_OPENING_40`·`VIDEO_ASPECT` 가 **같은 출처 iframe 안쪽과 shadowRoot 까지**(최대 4단계) `<video>` 를 찾습니다. cross-origin iframe 은 `contentDocument` 가 `null` 이라 조용히 건너뜁니다.
  - 상태를 읽지 못해도(`state` 빈 문자열) 웹 전체화면이 열리면 **처음 15초 동안 우측 하단에 단추를 무조건 표시**합니다(`showFullscreenSkipForOpening`).
  - 단추를 누르면 `SKIP_OPENING_40` 을 실행하고, 영상을 못 찾았으면(빈 문자열) `customView`·`fullscreenHolder`·`webView` 에 `KEYCODE_DPAD_RIGHT` 4회와 `KEYCODE_MEDIA_FAST_FORWARD` 를 보내는 폴백(`skipOpeningByKeys`)을 시도합니다. 응답이 없으면 0.7초 뒤에도 폴백을 보냅니다.
- 버전: `versionCode = 16`, `versionName = "2.1.4"`. 고정 서명 키(`9d42d778…`)·`GEMINI_API_KEY`(CI secret) 그대로.

## v2.1.3 새 소식 (6가지)

- **🧚 흰 바탕 핑크벨 아이콘** — 런처 아이콘을 흰 바탕 위의 핑크벨(요정)로 바꿨습니다. 적응형(`mipmap-anydpi-v26/ic_launcher.xml` = 흰 배경 + `mipmap-*/ic_launcher_foreground.png`)과 둥근 아이콘·옛 기기용 아이콘(`mipmap-*/ic_launcher.png`, `ic_launcher_round.png`)을 모두 새로 만들었습니다. (`res/values/colors.xml` 의 `launcher_bg` = `#FFFFFF`)
- **🎬 앱 안 재생 창 화면이 안 나오던 문제 수정** — `VideoView`(SurfaceView)에 직접 걸려 있던 `setBackgroundColor(BLACK)` 이 영상 위를 덮어 소리만 나던 것을, **`TextureView` + `MediaPlayer`** 로 바꿔 영상이 정상으로 보이게 했습니다. 검은 배경은 뒤쪽 컨테이너에만 있습니다. 8배 확대·이동(팬)·꽉찬화면은 그대로이고, ±10초·배속(0.75x~2x) 단추를 더했습니다. (`VideoPlayerDialog`)
- **🛡️ 와이파이/SKT SNI 우회 강화** — WebView(Chromium)의 TLS 1.3 ClientHello(양자내성 `X25519MLKEM768` 포함 시 1,700B+)를 **첫 레코드 끝까지** 읽고, **TLS 레코드 자체를 두 개의 유효한 Handshake 레코드로 나눠** SNI 호스트명 한가운데를 가르는 방식(ByeDPI·유니콘 계열)으로 바꿨습니다. `dohLookup()` 에 IP 직접 DoH(`https://1.1.1.1/dns-query`, `https://8.8.8.8/resolve`)를 백업으로 더했습니다. 스모크 테스트는 같은 알고리즘을 옮긴 `tools/sni_split_probe.py`(파이썬, 미니 프록시)로 `jusocon29.com` TLS 분할 핸드셰이크 → HTTP 200 을 확인했고(`parts=[162, 1416]`), JDK 판 `tools/TlsSplitProbe.java` 로도 같은 방식으로 돌려 볼 수 있습니다. (`SniBypassProxy`)
- **🔊 TTS 요약을 지니 AI(구글 Gemini)로** — 200자보다 긴 본문을 `gemini-3.5-flash-lite` 에 보내 *"특수문자·해시태그·괄호·ㅋㅋ 없이 말로 읽어 주기 자연스러운 한국어 구어체 3~5문장"* 으로 줄인 뒤 **Edge 신경망 여성 음성(SunHi)** 으로 읽습니다. 열쇠가 없거나 오프라인·실패면 기존 `Reader` 기기 안 요약으로 조용히 넘어갑니다. (`AiSummary`, `MainActivity.speakBody`)
- **🪟 홈으로 나가면 자동 작은 창(PiP)** — 영상 재생 중 홈/다른 앱으로 나가면 `enterPictureInPictureMode` 로 넘어가 계속 봅니다. 웹 전체화면(`FullscreenHolder`)과 앱 안 재생 창(`VideoPlayerDialog`) 모두. 매니페스트에 `supportsPictureInPicture="true"` 를 더하고, 작은 창으로 바뀔 때 화면을 새로 만들지 않도록 `configChanges` 에 `screenSize`·`smallestScreenSize`·`screenLayout` 을 두었습니다.
- **⏭️ 오프닝 건너뛰기(+40초)** — 재생 초반 3분 안에 오른쪽 아래에 넷플릭스 스타일 `오프닝 건너뛰기` 단추가 뜨고, 누르면 40초 앞으로 이동한 뒤 바로 사라집니다. 누르지 않아도 15초 뒤 자동으로 사라집니다. 웹 전체화면(`Scripts.FULLSCREEN_VIDEO_STATE`/`SKIP_OPENING_40`)과 앱 안 재생 창 모두.

## v2.1.1 새 소식 (동영상 화면을 v2.0.0 스타일로 되돌림)

v2.1.0 에서 넷플릭스 스타일로 바꿨던 전체 화면·재생 창이 기기에서 어색해, **`FullscreenHolder`(MainActivity)와 `VideoPlayerDialog` 를 v2.0.0 모습으로 되돌렸습니다.**

- **↩️ 되돌린 것**
  - 전체 화면: 구석의 `⛶ 꽉찬화면` 단추 하나 — **1배 → 꽉찬화면 → 5배** 순서로 돕니다. 밝기·소리는 화면 가운데 짧은 안내(`☀️ 밝기 65%` / `🔊 볼륨 50%`).
  - 앱 안 재생 창: 아래 한 줄 `⏸ · 시간 · 막대 · 전체 길이`, 화면을 한 번 누르면 재생/멈춤.
  - 새로 넣었던 `HudGauge.kt`(세로 막대 게이지), `🔒 잠금`, `⚡ 배속`, `⛶ 원본/꽉찬화면`·`↺ 10 / 10 ↻` 단추, `VIDEO_COVER`(페이지 `<video>` 에 `object-fit: cover` 를 거는 꽉찬화면)를 뺐습니다.
- **✅ 그대로 남긴 것**
  - `.ts .m2ts .avi .flv .wmv .mpg .mpeg .ogv` 와 `video/*` 파일을 앱 안 재생 창에서 열기 (`VideoPlayerDialog.isVideoFile`, `DownloadsSheet.openPublic`/`openLocked`)
  - 두 손가락 **5배** 확대 (전체 화면·재생 창)
  - 링크를 0.5초 꾹 누르면 미리보기 카드, **3초 계속 누르면 이동**, 손을 떼면 곧바로 닫힘 + 뒤 화면 블러 (`Scripts.PEEK`, `MainActivity.showPeek`/`setPeekBlur`)
  - 🧚 **지니 AI(구글 Gemini)** — 키는 CI secret `GEMINI_API_KEY` 에서 `BuildConfig.GEMINI_API_KEY` 로 심고, 없으면 무료 Pollinations 로 답합니다. (`AiChatDialog`)
  - 고정 서명 키(`9d42d778…`), `REQUEST_INSTALL_PACKAGES` 없음

## v2.1.0 새 기능 (4가지)

> ⚠️ 아래 네 번째(넷플릭스 스타일 전체 화면·재생 창)는 **v2.1.1 에서 v2.0.0 모습으로 되돌렸습니다.** 앞의 세 가지(모든 영상 형식·꾹 눌러 미리보기·미리보기 블러)는 그대로입니다.

- **🎞 모든 영상 형식을 앱 안에서 재생** — 다운로드 목록에서 `.mp4 .mkv .webm .mov .m4v .3gp` 뿐 아니라 **`.ts .m2ts .avi .flv .wmv .mpg .mpeg .ogv`** 도 누르면 지니브라우저 재생 창에서 열립니다. 확장자를 몰라도 파일이 `video/*` 로 잡히면 재생합니다. (`VideoPlayerDialog.isVideoFile`, `DownloadsSheet.openPublic`/`openLocked`)
- **👀 꾹 눌러 미리보기: 손가락만으로** — 웹페이지에서 링크를 누르고 있으면 **0.5초에 화면 84%×62% 둥근 카드**가 뜨고 맨 위 가는 막대가 3초 동안 차오릅니다. **3.0초까지 계속 누르고 있으면 그 주소로 이동**, **손을 떼거나(touchend/touchcancel) 20px 넘게 움직이면 곧바로 닫힙니다**. 이동·새 탭·닫기 단추는 없앴습니다. 카드는 손가락을 가로채지 않도록(`dispatchTouchEvent → false`) WebView 가 계속 같은 손가락을 받습니다. (`Scripts.PEEK`, `MainActivity.showPeek`/`hidePeek`)
- **🌫 미리보기 동안 원본 화면 블러** — 미리보기가 떠 있는 동안 뒤의 웹페이지가 흐려지고 어두운 막이 깔립니다. Android 12+ 는 WebView 에 직접 `RenderEffect`(20px) 블러를, Android 10~11 은 CSS `filter: blur(8px)` 를 씁니다. 손을 떼거나 이동한 순간 블러와 막을 **즉시** 걷어 냅니다. (`MainActivity.setPeekBlur`)
- **📺 넷플릭스 스타일 전체 화면 · 재생 창**
  - 전체 화면: `⛶ 원본 / 꽉찬화면` — 꽉찬화면은 화면을 늘리는 대신 페이지 `<video>` 에 `object-fit: cover` 를 걸어 **영상 비율은 그대로 두고 화면만 덮게** 합니다(사이트 재생기 막대·단추·자막이 화면 안에 남음). 영상 요소를 못 찾으면 예전처럼 화면 배율로 채웁니다. `🔒 잠금` 으로 잘못 누름을 막고, 왼쪽=밝기·오른쪽=소리는 **세로 막대 게이지 + %** 로 보여 줍니다. 두 손가락 확대는 **1~5배**. (`FullscreenHolder`, `HudGauge`)
  - 앱 안 재생 창: 가운데 `↺ 10 · ▶/⏸ · 10 ↻`(화면 왼쪽·오른쪽 두 번 누르기 = ±10초), 아래 얇은 재생 막대와 `01:23 / 24:50`, 단추 줄 `⚡ 1.0x`(1.0→1.25→1.5→2.0→0.75) · `🔒 잠금` · `⛶ 원본/꽉찬화면`, 밝기·소리 세로 게이지, 두 손가락 **5배** 확대, 재생 중 3초 뒤 조작이 사라지고 화면을 누르면 다시 나옵니다. (`VideoPlayerDialog`)

## v2.0.0 새 기능 (14가지)

- **🔊 TTS 요약해서 읽기** — 이제 **300자가 넘는 글은 4~5문장으로 요약**해 읽습니다. (v1.9.0 까지는 1,500자 이하·40줄 이하를 모두 짧은 글로 봐서 판 글·블로그 글도 통째로 읽혔습니다.) 🛡 설정의 `🔊 TTS 요약해서 읽기` 스위치(기본 켜짐)를 끄면 본문을 통째로 읽습니다. (`Reader.isShort`, `Reader.wholeReading`, `MainActivity.speakBody`)
- **🔥 자주 가는 사이트 TOP 5 에 즐겨찾기도 포함** — 구글·유튜브·네이버·티비몬처럼 즐겨찾기에 있는 사이트도 자주 가면 TOP 5 에 그대로 나옵니다. (`VisitStats.record`/`top`)
- **⌨️ AI 채팅 키보드 가림 해결** — 대화 창을 화면 전체 높이(MATCH_PARENT)로 띄우고 `SOFT_INPUT_ADJUST_RESIZE`, `decorView` 의 보이는 영역(`getWindowVisibleDisplayFrame`)을 재서 키보드 높이만큼 입력줄을 띄우고 목록을 맨 아래로 내립니다. (`AiChatDialog.show`)
- **👆 첫 화면 꾹 누르기 메뉴 정리** — 단추 글자를 `⭐ 추가 · 🗑️ 삭제 · ✕` / `☆ 빼기 · 열기 · ✕` 로 짧게 바꿔 잘리지 않고, 누르면 창이 바로 닫힙니다.
- **⏱ 취침 타이머 알림 수정** — 설정 창을 열 때 콤보 박스가 처음 값을 고르며 뜨던 `취침 타이머를 껐어요` 알림을 없앴습니다. 실제로 걸린 타이머가 있을 때만 껐다는 안내가 나옵니다. (`sleepSpinnerReady`)
- **▶ 다운로드·잠금 영상 앱 안 재생** — 목록에서 `.mp4 .mkv .webm .mov .m4v .3gp` 를 누르면 지니브라우저 자체 재생 창이 열립니다. 재생/멈춤·남은 시간 막대, **왼쪽=밝기·오른쪽=소리** 상하 제스처, 두 손가락 확대. **잠근 영상은 4자리 비밀번호만 넣으면 Download 폴더로 옮기지 않고 바로 재생**합니다. (`VideoPlayerDialog`)
- **⭐ 즐겨찾기 한 줄 5칸** — 첫 화면 즐겨찾기를 `repeat(5, minmax(0,1fr))` 격자와 작은 타일로 바꿔 기본 5곳이 두 줄로 넘어가지 않습니다. (`HomePage`)
- **👀 링크 꾹 눌러 미리보기(Peek)** — 웹페이지에서 링크를 0.5초 누르면 화면 82%×65% 의 둥근 카드에 그 주소를 미리 띄우고 `[이동] [새 탭] [닫기]`, **1.3초까지 계속 누르고 있으면 바로 그 주소로 이동**합니다. (`Scripts.PEEK`, `MainActivity.showPeek`)
- **🎬 지금 페이지의 영상만** — 탭마다 `pageGen` 번호를 두고 `onPageStarted`·`doUpdateVisitedHistory`·`goHome` 에서 올려, 네트워크·플레이리스트 검사·페이지 스크립트가 늦게 보고한 영상이 **이전 페이지 것으로 섞이지 않게** 했습니다. (`ShieldWebView.pageGen`, `StreamProbe`)
- **🗂 삼성 인터넷 스타일 탭 화면** — 탭을 바꾸거나 탭 창을 열 때 지금 화면을 0.35배 그림으로 담아, **2열(태블릿 4열) 카드 격자**로 보여 줍니다. 지금 탭은 강조색 테두리, 카드 오른쪽 위 `✕` 로 닫고, 아래 `＋ 새 탭`. (`MainActivity.tabCard`)
- **📜 스크롤하면 주소창·하단 바 숨김** — 아래로 18dp 넘게 스크롤하면 두 바가 부드럽게 사라지고, 위로 12dp·맨 위·페이지 이동·홈에서 다시 나타납니다(첫 화면·주소 입력 중·전체 화면에서는 그대로). (`ShieldWebView.onScrollChanged`, `MainActivity.onContentScroll`)
- **✏️ 다운로드 이름 바꾸기** — 길게 누르기 메뉴에 `✏️ 이름 바꾸기` 를 넣었습니다. **잠근 파일**(앱 안 파일 + 목록)과 **공개 파일**(MediaStore `DISPLAY_NAME` 또는 `File.renameTo`) 모두 되고, 확장자를 빼면 원래 것을 붙입니다. 다른 앱이 만든 파일은 안드로이드가 막으므로 안내합니다. (`DownloadsStore.rename`, `LockedStore.rename`)
- **⬇ 작은 동그란 숫자 배지** — 내려받기 단추를 `⬇` 아이콘 + 15dp 원형 배지로 바꿔 `24`·`99+` 같은 숫자가 잘리지 않습니다. (`MainActivity.updateDownloadButton`)
- **🧚 새 앱 아이콘** — 토끼 대신 **민트빛 요정 지니**(반짝이는 눈·미모·가는 날개·금빛 별 3개). 런처 적응형 아이콘과 첫 화면 머리 그림을 함께 바꿨습니다. (`res/drawable/ic_launcher_foreground.xml`, `HomePage.FAIRY`)

## v1.9.0 새 기능 (4가지)

- **⛶ `꽉찬화면`에서도 밝기 · 볼륨 상하 제스처** — v1.8.0 의 제스처는 배율이 `1.05` 이하일 때만 동작해서, `꽉찬화면`(1.25~1.35배)에서는 한 손가락 위아래 끌기가 밝기·볼륨 대신 화면 이동으로 빠졌습니다. 이제 지금 영상의 **꽉찬화면 배율 + 0.05배까지** 왼쪽=밝기, 오른쪽=볼륨이 되고, 한 손가락 이동(팬)은 그보다 더 확대했을 때만 합니다(꽉찬화면 안에서는 두 손가락으로 옮김). (`FullscreenHolder.fillScale`)
- **✨ AI 채팅은 지니 AI 하나로** — 채팅 머리의 `제미나이` · `클로바X` 알약 단추를 없애고, 안에 든 지니 AI 대화(`☰ 목록` · `＋ 새 대화` · 모델 선택)만 남겼습니다. (`AiChatDialog`)
- **🔢 하단 탭 단추: 둥근 네모 + 숫자, 가운데 배치** — 하단 바의 탭 단추를 크롬처럼 **1.6dp 테두리 · 모서리 5dp 의 둥근 네모**(22dp) 안에 굵은 숫자만 넣은 모양으로 바꾸고, `◀ ▶ ↻ 🏠 [1] ★ 🌐한 EN 🔊` 처럼 하단 바 가운데로 옮겼습니다. 탭이 2개 이상이면 테두리·숫자가 강조색, 하나면 회색입니다. 누름 영역은 상자보다 넓게 잡아 누르기 쉽습니다. (`MainActivity.tabBox`, `updateTabButton`)
- **🛡 앱 설치 권한(`REQUEST_INSTALL_PACKAGES`) 제거** — Play Protect 의 '유해한 앱' 경고를 띄우던 권한을 매니페스트에서 뺐습니다. 그래서 `🔄 새 버전 확인`은 새 버전 APK 를 앱 안에서 설치하지 않고, 안드로이드 기본 내려받기(`DownloadManager`)로 다운로드 폴더에 받은 뒤 **완료 알림을 눌러 폰 기본 설치기로 설치**합니다. 내려받기를 시작하지 못하면 릴리스 페이지를 지금 탭에서 엽니다. 고정 서명 키는 그대로라 새 버전은 지우지 않고 덮어 설치됩니다. 앱 안 다운로드 목록에서 APK 를 누르면 바로 설치하지 않고 다운로드 폴더로 안내합니다. (`AndroidManifest.xml`, `Updater.downloadUpdate`, `DownloadsSheet.showApkGuide`)

## v1.8.0 새 기능 (10가지)

- **🗂 하단 다중 탭 (최대 12개)** — 하단바 오른쪽의 작은 둥근 상자(`1`, `2`, `3` …)가 지금 탭 수를 보여 줍니다. 누르면 둥근 **탭 바꾸기 창**이 열려 열린 탭의 제목·주소를 보고, 골라서 이동하거나 `✕` 로 닫거나 `＋ 새 탭` 으로 첫 화면 탭을 더 엽니다. 지금 탭을 닫으면 옆 탭으로, 남은 탭이 없으면 첫 화면 탭이 새로 열립니다. 뒤로·앞으로·새로고침·홈·번역·EN·읽어 주기·글꼴·글자 크기는 **지금 보이는 탭**에서 동작합니다 (`MainActivity`, `tabs`/`activeIndex`).
- **⭐ 주소창을 누르면 플로팅 즐겨찾기 · TOP 5** — 주소창에 포커스가 가면 바로 아래에 둥근 카드가 떠서 즐겨찾기와 자주 가는 사이트 TOP 5 를 알약 단추로 보여 줍니다. 누르면 그 주소가 지금 탭에서 열리고 키보드가 내려가며 카드가 사라집니다. 바깥을 누르거나 주소를 보내면 닫힙니다 (`showQuickPanel`).
- **🔊 읽어 주기: 짧은 글도 본문만, 해시태그 뒤는 자르기** — 판의 새 구조(`TalkArticleBody-blocks`·`TalkArticleBody`·`#pannContent` …)나 이름 붙은 본문 자리에서 10자 이상을 찾으면, **400자 미만이어도 페이지 전체 `<p>` 로 내려가지 않습니다**. 그래서 62자짜리 판 글에서 `#키워드` 태그·추천 목록을 읽지 않습니다. 본문 끝의 해시태그 줄·토큰은 `cutTailTags` 로 잘라 냅니다 (`Scripts.TTS_EXTRACT`).
- **🎤 AI 채팅 음성 입력** — 대화 입력칸 옆 `🎤` 를 누르면 안드로이드 음성 인식(`RecognizerIntent`, `ko-KR`)이 열리고, 알아들은 한국어 문장이 입력칸에 들어갑니다(바로 보내지는 않음). (`AiChatDialog`, `MainActivity.startVoiceInput`).
- **☀️🔊 전체 화면 상하 제스처: 왼쪽 밝기 · 오른쪽 소리** — 확대하지 않은 전체 화면 영상에서 화면 왼쪽을 위아래로 끌면 창 밝기(5%~100%), 오른쪽을 끌면 미디어 볼륨이 부드럽게 바뀌고 가운데에 `☀️ 밝기 65%` · `🔊 볼륨 50%` 안내가 잠깐 뜹니다. 전체 화면에서 나가면 원래 창 밝기로 되돌립니다. 확대한 상태(1.05배 초과)에서는 예전처럼 한 손가락·두 손가락으로 영상을 옮깁니다 (`FullscreenHolder`).
- **📱 태블릿 큰 화면 대응** — 모든 팝업 폭을 `min(화면의 92%, 560dp)` 로 제한해 12.7인치 태블릿에서도 가장자리까지 늘어나지 않습니다. 첫 화면은 `max-width:780px` 가운데 정렬 + `repeat(auto-fill, minmax(110px,1fr))` 격자라 폰에서는 5칸, 태블릿에서는 더 넓게 배치됩니다 (`Dialogs.show`, `AiChatDialog`, `HomePage`).
- **🗒 AI 채팅 대화 목록** — 대화를 `filesDir/ai_chats.json` 에 여러 개로 저장합니다(첫 질문이 제목, 마지막 사용 시각, 메시지들). 머리의 `☰ 목록` 에서 지난 대화를 골라 이어 쓰거나 `✕` 로 지우고, `＋ 새 대화` 로 새로 시작합니다.
- **⌨️ AI 채팅 키보드 가림 수정** — `SOFT_INPUT_ADJUST_RESIZE` 에 더해 ime 인셋만큼 카드 아래를 띄워, 키보드가 올라와도 입력칸·`전송` 단추가 키보드 위에 놓이고 대화 목록은 맨 아래로 스크롤됩니다.
- **💬 AI 첫 인사말 정리** — 첫 인사는 `안녕하세요, 지니 AI예요. 무엇이든 물어보세요.` 한 줄. 무료 한도 안내는 실제로 `402`/`429` 를 받았을 때만 보여 줍니다.
- **🔀 AI 전환 알약: 지니 AI · 제미나이 · 클로바X** — 채팅 머리의 알약 단추로 지니 AI 는 그대로, `제미나이`·`클로바X` 는 창을 닫고 지금 탭에서 `gemini.google.com` · `clova-x.naver.com` 을 엽니다.

## v1.7.0 새 기능 (11가지)

- **🔑 고정 서명 키 + 🔄 앱 안 새 버전 확인** — 빌드마다 새로 만들어지던 debug 키 대신, GitHub Actions Secrets(`SIGNING_KEY_BASE64`·`SIGNING_ALIAS`·`SIGNING_STORE_PASS`·`SIGNING_KEY_PASS`)에 넣어 둔 **하나의 release keystore**(PKCS12)로 서명합니다. 그래서 이제 새 버전을 지우지 않고 덮어 설치할 수 있습니다. 🛡 설정의 `🔄 새 버전 확인` 은 `api.github.com/repos/ryujini/clean-shield-browser/releases/latest` 를 읽어 지금 버전(`BuildConfig.VERSION_NAME`)과 견주고, 새 버전이 있으면 APK 를 앱 캐시에 내려받아 설치 화면을 띄웁니다(설치 허용이 꺼져 있으면 설정 화면을 열어 줌). `app/build.gradle.kts` 의 `signingConfigs`, `Updater.kt` 참고.
  - ⚠️ v1.6.0 은 build 마다 다른 debug 키로 서명돼 있어, **v1.7.0 은 한 번만 기존 앱을 지우고 새로 설치**해야 합니다(그때 앱 설정은 초기화). 그다음 버전부터는 덮어 설치가 됩니다.
- **✨ 자체 AI 채팅** — 홈의 `✨ AI` 가 duck.ai 웹페이지 대신 **앱 안 채팅 창**을 엽니다. 둥근 카드·다크모드·고른 글꼴 그대로이고, 위에 모델 선택 콤보박스와 `지우기`, 아래에 입력칸과 `전송` 이 있습니다. API 키가 필요 없는 `https://text.pollinations.ai/` 에 `{"messages":[...],"model":"..."}` 를 보내 답을 받습니다. 모델 목록은 앱이 열릴 때 `text.pollinations.ai/models` 에서 새로 읽어 오고, 무료 한도(IP당 45초에 1회)에 걸리면 그 사실을 한국어로 알려 줍니다 (`AiChatDialog.kt`).
- **🌙 다크모드·글꼴·글자 크기 변경이 첫 화면에 즉시 반영** — 화면을 다시 만들 때 `savedInstanceState` 로 **예전 홈 HTML** 이 되살아나던 문제를 고쳤습니다. 첫 화면을 보고 있었다면 새 설정으로 홈을 다시 그립니다 (`reloadHomeOnCreate`).
- **⏱ 취침 타이머를 설정 창 안 콤보 박스로** — 팝업을 한 번 더 띄우던 방식을 없애고, 설정 줄 안의 드롭다운(`끄기 · 1분 · 2분 · 5분 · 10분 · 15분 · 20분 · 30분 · 1시간`)에서 고르면 바로 적용됩니다. 옆에 `남은 시간 MM:SS` 가 1초마다 줄어듭니다 (`SkinSpinnerAdapter`, `sleepTicker`).
- **🔊 읽어 주기에서 해시태그 제외** — 본문 추출 규칙에 `[data-section="TalkArticleBody-tags"]`, `.tag`, `.tags`, `.tag_list`, `[class*="tag"]`, `[class*="keyword"]`, 태그 블록 안의 `a[href*="tag"|"search"]` 를 넣고, 본문 끝의 `#단어` 줄/토큰도 걷어 냅니다. 또 판의 새 구조(`TalkArticleBody`)를 찾으면 짧은 글이라도 `article` 까지 내려가지 않아 공유 버튼·추천 목록을 읽지 않습니다 (`Scripts.TTS_EXTRACT`).
- **🔤 무료 한글 글꼴 12종 추가** — 앱 내장 4종에 더해 **주아체·도현체(배민)·마루부리·고운바탕·고운돋움·프리텐다드·검은고딕·개구체·송명·동글·구기·나눔손글씨 펜** 을 고를 수 있습니다. 앱 용량을 늘리지 않도록 **고를 때 한 번만 내려받아** `filesDir/fonts` 에 저장하고 그 뒤로는 인터넷 없이 씁니다(`FontStore.kt`). 내려받은 파일은 첫 4바이트(트루타입·오픈타입)로 글꼴인지 확인합니다.
- **🐛 외부 사이트에 글꼴이 안 먹던 문제(CORS) 수정** — `shouldInterceptRequest` 가 글꼴 응답에 `Access-Control-Allow-Origin: *` 등을 붙이지 않아 Chromium 이 다른 출처의 `@font-face` 를 버렸습니다. 이제 앱 assets 와 내려받은 글꼴 모두 CORS 헤더를 붙여 주고, `OPTIONS` 사전 요청도 처리합니다. 판 같은 외부 페이지에도 고른 글꼴이 적용됩니다.
- **↔ 좌우 에지 스와이프 뒤로·앞으로** — 화면 왼쪽 끝에서 밀면 뒤로, 오른쪽 끝에서 밀면 앞으로. 충분히 밀면 반투명 `◀`·`▶` 표시가 뜨고 손을 떼면 이동합니다. 🛡 설정에서 켜고 끕니다(기본 켜짐).
- **🔗 주소창을 누르면 주소 전체 선택** — `setSelectAllOnFocus(true)` 로 바로 새 주소를 칠 수 있고, 이미 포커스가 있는데 한 번 더 누르면(아직 고치지 않았을 때) 다시 전체 선택합니다.
- **⛶ 전체 화면 흰 여백 제거 + 꽉찬화면 배율** — 전체 화면에서 창이 시스템 바·디스플레이 컷아웃 아래까지 늘어나고 배경을 모두 검게 칠해 오른쪽 흰 띠가 사라집니다(`layoutInDisplayCutoutMode = SHORT_EDGES`, `WindowCompat.setDecorFitsSystemWindows(false)`, `WindowInsetsControllerCompat`). `꽉찬화면` 은 영상의 실제 비율과 화면 크기로 `max(화면W/영상W, 화면H/영상H)` 를 계산해(16:9 영상이 20:9 화면이면 1.25배 이상) 화면 가운데를 기준으로 늘립니다.
- **👐 두 손가락으로 확대하면서 이동** — 확대된 상태에서는 손가락 하나로 끌어 옮길 수 있고, **두 손가락을 함께 움직여도** 그 중심점 이동만큼 영상이 따라 움직입니다(사진 앱과 같은 방식). 손가락 하나를 떼도 남은 손가락 위치에서 이어집니다.

## v1.6.0 새 기능 (16가지)

- **🔊 읽어 주기: 판 글은 요약하지 않고 그대로** — 네이트 판(`m.pann.nate.com`)의 새 화면 구조(`[data-section="TalkArticleBody"]`)와 예전 구조(`#pannContent`, `#contentArea`, `.posting`, `.view-content` …)를 먼저 찾고, 제목(`header#talk-article h1`)을 따로 뽑아 맨 앞에 붙인 뒤 댓글·베스트·추천·광고 블록을 지웁니다. 1,000자 이하(또는 20줄 이하 짧은 줄글)는 **문장을 잘라 내지 않고 본문 전체를** 읽고, 긴 기사만 예전처럼 4~6문장으로 요약합니다 (`Scripts.TTS_EXTRACT`, `Reader.forReading`).
- **⛶ 전체 화면 영상 확대·이동** — 전체 화면에서 손가락 두 개로 **1배~5배** 확대, 확대 중에는 한 손가락으로 끌어 옮깁니다. 구석의 작은 단추는 `⛶ 꽉찬화면` → `5배` → `1배` 순서로 돌며, 영상의 실제 비율(`videoWidth/videoHeight`)을 읽어 화면을 꽉 채우는 배율을 계산합니다 (`MainActivity.FullscreenHolder`).
- **🔒 다운로드 목록 4자리 비밀번호 잠금** — 목록의 파일을 **길게 누르면** `🔒 4자리 비밀번호로 잠금`·열기·공유·삭제 메뉴가 뜹니다. 처음 잠글 때 4자리 숫자를 두 번 받아 SHA-256(난수 + 비밀번호)으로만 저장하고, 잠근 파일은 앱 전용 `filesDir/locked` 로 옮긴 뒤 공개 `Download/` 사본과 MediaStore 항목을 지웁니다. 그래서 삼성 '내 파일'·갤러리에는 나타나지 않고 지니브라우저 목록에만 `🔒` 로 남습니다. 열기·공유·삭제·잠금 해제는 비밀번호를 넣어야 하고, 잠금을 풀면 `Download/CleanShield` 로 다시 내보내 다른 앱에서도 보입니다 (`LockedStore.kt`, `DownloadsSheet.kt`). DownloadManager 가 만든 파일처럼 소유자가 달라 바로 못 지우는 원본은 Android 11+ 의 삭제 확인 창을 띄웁니다.
- **🏠 홈: 자주 가는 사이트에 방문 횟수** — TOP 5 카드 오른쪽에 `12회` 처럼 방문 횟수를 보여 줍니다.
- **⭐ 홈: 사이트 길게 누르기** — 자주 가는 사이트를 길게 누르면 `⭐ 즐겨찾기에 추가` / `🗑️ 목록에서 삭제`, 즐겨찾기를 길게 누르면 `☆ 즐겨찾기에서 빼기` 가 뜹니다. 즐겨찾기에 넣은 사이트는 TOP 5 에서 빠져 같은 사이트가 두 번 보이지 않습니다 (`HomePage` 길게 누르기 + `MainActivity.showHomeLongPress`, `VisitStats.top(limit, exclude)`).
- **🐰 홈 상단 새 토끼 아이콘** — 런처 아이콘과 같은 민트 원 위 웃는 토끼를 홈 머리에 넣었습니다.
- **🌙 다크모드** — 🛡 설정의 `🌙 다크모드` 를 켜면 상단바·주소창·하단바·홈·모든 팝업·다운로드 목록이 어두운 색으로 바뀌고, WebView 도 `setAlgorithmicDarkeningAllowed`(또는 `FORCE_DARK`)로 어두워집니다. 색은 `Skin.kt` 한 곳에서 정합니다.
- **🚫 `tvmon1.com` 광고 배너 제거** — `.banner_wrap`, `.banner_wrap2`, `.row-banner`, `#single-banner-container`, `#fixed-banner-container-1~3` 를 CSS 로 숨깁니다. 영상 재생(`video`/`embed`/`bunny-video`)은 건드리지 않습니다 (`AdBlocker.isTvmonHost`, `Scripts.tvmonCss`).
- **📌 홈 기본 즐겨찾기에 티비몬** — 구글·유튜브·네이버·네이버웹툰·**티비몬(`tvmon1.com`)** 다섯 곳.
- **🔗 검색엔진에서는 이동 확인창 없이** — 구글·네이버·다음·빙·DuckDuckGo·야후 등 검색 결과에서 링크를 누르면 "이동하시겠습니까?" 를 띄우지 않고 바로 이동합니다 (`AdBlocker.isSearchEngineHost`).
- **⏱ 취침 타이머** — 🛡 설정에서 `끄기 / 5분 / 10분 / 30분 / 1시간` 을 고르면 설정 창에 `남은 시간 MM:SS` 가 실시간으로 보이고, 전경 서비스 알림에도 5초마다 갱신됩니다. 시간이 다 되면 화면의 모든 `video·audio` 를 멈추고 서비스를 끝냅니다 (`MainActivity.sleepTicker`, `MediaPlayService`).
- **✨ AI** — 홈 오른쪽 위 `✨ AI` 를 누르면 무료 웹 AI 채팅 `https://duck.ai` 가 열립니다.
- **🔤 글꼴 · 🔠 글자 크기** — 나눔고딕·나눔고딕코딩·나눔명조·둥근고딕(나눔스퀘어라운드, 모두 한글 11,172자 전체, 합계 약 5MB) 네 가지를 앱에 넣고, 글자 크기는 85/100/115/130% 중에서 고릅니다. 앱 화면 전체(상단바·주소창·팝업·설정·목록)에 서체와 크기가 적용되고, 웹페이지에는 `textZoom` 과 `@font-face`(앱 assets 을 `WebViewAssetLoader` 로 `https://appassets.androidplatform.net/assets/…` 에서 제공)로 적용합니다. 아이콘 글꼴(`xi-*`, `fa-*`, `material-icons`, `svg`)은 빼 두어 아이콘이 네모로 바뀌지 않습니다 (`Skin`, `Scripts.fontCss`).
- **🎨 팝업 디자인 통일** — 설정·영상 목록·다운로드 목록·길게 누르기 메뉴·비밀번호 입력·이동 확인창을 모두 24dp 둥근 카드 + 알약 버튼 + 다크/라이트 색으로 다시 그렸습니다 (`Dialogs`).
- **🔄 페이지를 옮기면 영상 목록 즉시 초기화** — `onPageStarted`, `doUpdateVisitedHistory`(주소가 바뀔 때), 🏠 홈으로 갈 때 감지 목록을 비우고 ⬇ 배지를 원래대로 돌립니다.
- **🔥 실시간 인기 검색어 1~10위** — `https://api.signal.bz/news/realtime` 의 `top10[]` 을 받아 홈에 1~10위로 보여 주고, 누르면 네이버에서 검색합니다. 실패하면 `https://trends.google.com/trending/rss?geo=KR` 로 자동 대체합니다 (`Trending.kt`).

## v1.5.0 새 기능

- **🚫 `yadongkorea21.com` 내부 광고 제거** — 이 사이트는 같은 출처의 `/live/ads.json` 을 받아 배너·팝업을 그리고 배너 그림을 `/live-ads/` 에서 가져옵니다. 광고 차단이 켜져 있으면 `shouldInterceptRequest` 가 그 요청에 `{"ok":true,"banners":[]}` 를 `application/json` 으로 돌려주고(페이지 스크립트가 JSON 을 읽다 멈추지 않도록 빈 파일이 아니라 정상 JSON), `/live-ads/` 그림은 빈 응답으로 막습니다. `/yd-vad-gate.js` 가 영상 앞에 광고를 끼워 넣지 않도록 이 사이트에서만 쿠키 `yd-vad12-seen=1` 을 심고, 영상 재생(`api.ydydapi1.com` / `/embed/frame`)은 건드리지 않습니다 (`AdBlocker.isYadongAdsJson`, `isYadongAdAsset`, `MainActivity.emptyAdsResponse`).
- **📁 앱 안 다운로드 목록** — `📁 다운로드 폴더 열기` 가 시스템 파일 앱을 띄우던 것을, 앱 안 목록 화면으로 바꿨습니다. `MediaStore.Downloads` 와 `Download/`·`Download/CleanShield`·`Download/JiniBrowser` 를 함께 읽어 이름·크기(KB/MB)·수정 시각을 보여 주고, 줄을 누르면 열기(`FileProvider` content URI, `ACTION_VIEW`), `공유`(`ACTION_SEND`), `✕` 삭제(확인 창)가 됩니다. 아래쪽 `🗂 시스템 파일 앱으로 열기` 는 예전 방식 그대로 남겨 둡니다. ⬇ 시트·첫 화면·🛡 설정 어디서든 같은 목록이 열립니다 (`DownloadsStore.kt`, `DownloadsSheet.kt`).
- **🏠 홈 화면 개편** — 고정 바로가기를 **구글·유튜브·네이버·네이버웹툰** 네 개만 남기고(TVMON·다음·Netflix·Twitch 제거), 그 아래에 **자주 가는 사이트 TOP 5** 를 1~5위로 보여 줍니다. 페이지가 열릴 때마다 루트 도메인 단위로 방문 횟수와 페이지 제목을 `visit_stats` 에 쌓고(구글·유튜브·네이버, `about:blank`, `data:`, 첫 화면, 오류 페이지 제외), 홈으로 올 때마다 다시 그립니다 (`VisitStats.kt`, `HomePage.kt`).
- **🎯 EN 버튼: 웹페이지 검색창 직접 번역** — 툴바의 EN 을 누르면 WebView 포커스가 풀려 `document.activeElement` 가 사라지는 문제를, 페이지에 넣는 `focusin` 리스너(`window.__csLastInput`)로 해결했습니다. 마지막으로 입력하던 `input`/`textarea`/`contenteditable` 칸에 한글이 있으면 ML Kit 으로 영어로 바꿔 **그 칸에 그대로** 넣고, `HTMLInputElement.prototype` 의 value setter + `input`·`change` 이벤트로 구글·유튜브 같은 SPA 검색창도 바뀐 값을 알아채게 합니다. 주소창에 방금 입력한 한글이 있으면 예전처럼 주소창을 먼저 바꾸고, 둘 다 아니면 주소창 → 클립보드 순서로 넘어갑니다 (`Scripts.EN_FIELD`).
- **🛡 설정 이름 정리** — `HTTPS 우선 연결 (보안 연결)` → **`HTTPS 보안연결`**, `HTTPS(SNI) 우회 연결` → **`HTTPS 우회연결`**. 설명 문장도 같은 이름으로 맞췄습니다.
- **🔊 읽어 주기 음성 업그레이드** — 이제 **Microsoft Edge 신경망 음성**(`ko-KR-SunHiNeural`)으로 읽습니다. 앱이 Edge 읽어 주기 서비스에 직접 붙어 MP3 를 받아 `MediaPlayer` 로 재생하며, 서버·API 키는 쓰지 않습니다. 지금 서비스가 요구하는 **v2 `Sec-MS-GEC` 토큰**(윈도우 파일타임 5분 내림 + 신뢰 토큰을 변형 SHA-256·CS64 로 섞은 `<16hex>-<64hex>`)을 매 요청마다 계산해 붙입니다. 네트워크가 없거나 8초 안에 오디오를 못 받으면 **기기 TTS** 로 조용히 넘어가되, `ko-KR` 음성 중 품질이 높은(`QUALITY_HIGH` 이상)·네트워크·여성 음성을 먼저 고르고 말 속도는 1.03 배로 읽습니다. 멈춤(🔊 다시 누름)은 MediaPlayer·WebSocket·기기 TTS 를 함께 끄고 임시 MP3 를 지웁니다 (`EdgeTts.kt`, `TtsReader.kt`).
- **🐰 새 아이콘** — 민트-그린 그라데이션 위에 웃는 흰 토끼 얼굴(분홍 귀·볼, 반짝이)을 그린 적응형 벡터 아이콘. 가운데 66x66 안전 영역 안에만 그려 원형·스퀘어클 어떤 마스크에서도 잘리지 않습니다 (`ic_launcher_foreground.xml`, `ic_launcher_background.xml`, `ic_launcher_round.xml`).
- **이름 변경** — 앱 이름이 `클린 브라우저` → **`지니브라우저`** 로 바뀌었습니다(첫 화면·설정 하단·다운로드 알림 문구 포함). 받아 둔 파일이 사라지지 않도록 저장 폴더 `CleanShield` 는 그대로 두고, 목록에서는 `CleanShield` 와 `JiniBrowser` 를 모두 읽습니다.

## v1.4.0 새 기능

- **🕵️ HTTPS(SNI) 우회 연결 내장** — 통신사가 TLS ClientHello 의 SNI(사이트 이름)를 보고 막는 HTTPS 사이트(예: `jusocon29.com`)를 기기 안에서 뚫습니다. `SniBypassProxy.kt` 가 `127.0.0.1` 에 로컬 HTTP/CONNECT 프록시를 열고, `androidx.webkit` 의 `ProxyController.setProxyOverride()` 로 WebView 트래픽을 그쪽으로 보냅니다. 이름 풀이는 DoH(`dns.google` → `cloudflare-dns.com`, 결과 10분 캐시)로 하고 실패하면 시스템 조회로 넘어가며, `CONNECT` 에서 첫 TLS 기록을 ClientHello 안 SNI 한가운데에서 두 조각(1바이트 + SNI 중간까지 + 나머지)으로 나눠 보내 검사 장비가 이름을 한 패킷에서 못 찾게 합니다. 암호화는 그대로 통과하므로 인증서 검사는 브라우저가 계속 합니다. 🛡 설정의 `HTTPS(SNI) 우회 연결`(기본 켜짐, `snibypass`)로 켜고 끕니다.
- **🛡 설정 스위치 즉시 저장** — 예전에는 아래 `저장` 을 눌러야만 반영돼, 스위치를 끄고 `닫기`/뒤로가기로 나가면 다시 켜져 있었습니다. 이제 모든 스위치가 `setOnCheckedChangeListener` 에서 바로 `prefs` 에 저장하고 그 자리에서 적용합니다(광고차단 아이콘, 유튜브 새로고침, 프록시 on/off 등). 버튼은 `닫기` 하나이고, 스위치 줄은 위아래 여백을 넓혀 누르기 쉽게 했습니다.
- **🎧 유튜브 백그라운드 재생 수정** — `onPause` 에서 `WebView.onPause()` 를 안 부르는 것만으로는 부족했습니다. `ShieldWebView` 가 백그라운드·화면 꺼짐에서도 `onWindowVisibilityChanged(View.VISIBLE)` 로 Chromium 미디어 파이프라인을 유지하고, `Scripts.YOUTUBE` 가 `document.hidden`/`visibilityState`(`webkit*` 포함)를 "보이는 중"으로 고정한 뒤 `visibilitychange`·`webkitvisibilitychange`·`pagehide`·`freeze`·`blur` 를 막습니다. 그래도 플레이어가 스스로 멈추면 진짜로 숨겨진 동안에만 다시 재생하며, 사용자가 직접 누른 멈춤은 8초 동안 건드리지 않습니다. 화면이 꺼져 앱이 얼지 않도록 `MediaPlayService`(전경 서비스, `foregroundServiceType="mediaPlayback"` + `FOREGROUND_SERVICE_MEDIA_PLAYBACK`·`WAKE_LOCK` 권한)가 함께 뜹니다.

## v1.3.0 새 기능

- **📁 다운로드 폴더 바로가기** — ⬇ 다운로드 창 맨 위, 🏠 첫 화면 카드, 🛡 설정 세 곳에 `📁 다운로드 폴더 열기` 를 넣었습니다. `DownloadManager.ACTION_VIEW_DOWNLOADS` → DocumentsURI(`primary:Download`) → `resource/folder` 순서로 시도하고, 어느 파일 앱도 응답하지 않으면 무엇을 하면 되는지 알려 줍니다 (`DownloadsFolder.kt`).
- **유튜브 광고 차단** — youtube.com 안에서 오는 광고 요청(`/pagead/`, `/api/stats/ads`, `/get_midroll_info`, `/api/stats/atr`, `/ptracking`)만 골라 막습니다. `/youtubei/v1/player` 와 `googlevideo.com`(영상 데이터)은 절대 건드리지 않아 재생은 그대로입니다 (`AdBlocker.isYouTubeAd`). 페이지에는 광고 슬롯을 숨기는 CSS, 350ms 마다 광고 영상을 음소거하고 끝으로 넘기며 `.ytp-ad-skip-button` 계열을 누르는 스크립트를 넣습니다 (`Scripts.YOUTUBE`).
- **유튜브 백그라운드 재생** — `document.hidden`/`visibilityState` 를 `false`/`visible` 로 고정하고 `visibilitychange` 를 막으며, 🛡 설정의 `유튜브 백그라운드 재생` 이 켜져 있으면 `onPause` 에서 `WebView.onPause()` 를 부르지 않습니다. 화면을 꺼도 소리가 이어집니다.
- **🔊 본문 요약 읽어 주기** — 하단 바 `🔊` 을 누르면 본문만 뽑아(`article`·`main`·`[role=main]` 우선, 없으면 문단 수집, nav/header/footer/aside/광고 제외) 4~6문장으로 요약한 뒤 한국어 여성 음성으로 읽습니다. 영어·일본어 본문은 ML Kit 온디바이스 번역으로 한국어로 바꿔서 읽고, 읽는 중에 다시 누르면 즉시 멈춥니다. 요약은 위치·키워드 빈도·길이로 점수를 매기는 추출 요약이라 없는 내용을 지어내지 않으며, 서버도 API 키도 쓰지 않습니다 (`Reader.kt`, `TtsReader.kt`, `Scripts.TTS_EXTRACT`). TTS 는 `ko-KR` 음성 중 `ism`·`kod`·`yuna`·`sora`·`female` 같은 여성 음성을 먼저 고르고 `koc`·`koe` 는 피하며, 없으면 기본 한국어 음성으로 넘어갑니다. 긴 요약은 300자 단위로 잘라 `QUEUE_ADD` 로 이어 읽고 `onDestroy` 에서 `shutdown()` 합니다.
- **🔒 HTTPS 우선 연결** — 주소창 앞에 현재 연결 상태를 `🔒`(HTTPS) / `⚠`(HTTP) 로 표시하고(누르면 설명), 🛡 설정의 `HTTPS 우선 연결`(기본 켜짐)이 켜져 있으면 `http://` 주소를 `https://` 로 바꿔 엽니다. localhost·IP·포트가 붙은 주소는 건너뛰고, https 가 실패하면(`onReceivedError`/`onReceivedSslError`) 그 호스트만 기억해 두었다가 `http://` 로 한 번만 되돌아가 무한 반복을 막습니다.

## v1.2.0 새 기능

- **홈 화면 즐겨찾기 카드** — 시작 페이지에 `TVMON 드라마`(굿파트너 2 3화 · tvmon1.com) 카드를 추가했습니다. 눌러서 바로 이어 봅니다.
- **EN 버튼이 클립보드까지** — 주소창에 한글 검색어가 있으면 그것을, 비었거나 주소만 있으면 **방금 복사한 한글**을 영어로 바꿉니다. 결과는 주소창에 넣고 클립보드에도 다시 써 두며, 클립보드에서 가져온 경우 `클립보드 변환: <영문>` 토스트로 알려 줍니다. 둘 다 한글이 없으면 `검색창이나 클립보드에 한글이 없어요`.
- **확장자 없는 재생목록 탐지** — `…/c.html?token=…` 처럼 주소에 `.m3u8` 이 없는 재생목록은 응답 앞부분(2KB)을 읽어 `#EXTM3U` 를 확인해 찾습니다(`StreamProbe.kt`). 페이지당 최대 6회, 주소당 1회만 확인합니다.
- **blob(MSE) 플레이어 안내** — `hls.js` 가 `blob:` 주소로 조각을 그려 재생하는 영상은 ⬇ 아이콘이 주황 `⬇ !` 로 바뀌고, 왜 파일로 저장할 수 없는지 설명합니다.
- **암호화 스트림 안내** — 재생목록이 `SAMPLE-AES` 나 사이트 전용 방식(`mode=obfuscated`) 열쇠를 쓰면 저장 목록에 넣지 않고 이유를 보여 줍니다. 저장 도중 열쇠를 받아도 형식이 다르면 조각을 이어 붙이지 않고 멈춥니다.

## v1.1.0

- **광고 경유 링크(clk.sh 등) 자동 건너뛰기** — 파일 사이트가 다운로드 링크를 `clk.sh` 같은 단축 광고 페이지로 감싸 두는데, 그 안에 숨은 실제 주소를 풀어서 바로 안내합니다. (dlpsgame.com "1File" → downloadgameps3.net → 1fichier/gofile/rootz)
- **투명 전체 화면 광고 덮개 차단** — 화면을 덮고 있는 광고용 링크/빈 레이어의 터치를 막아, 아무 곳이나 눌렀을 때 광고로 튕기는 동작을 줄입니다.
- **외부 이동 차단 강화** — 다른 사이트로 이동할 때(탭한 링크 포함) 대상 호스트를 먼저 보여 주고 [이동] / [항상 허용] / [취소]를 고릅니다. `1fichier.com`, `mediafire.com`, `mega.nz`, `drive.google.com`, `gofile.io`, `pixeldrain.com`, `akirabox.com` 등 실제 파일 사이트는 바로 열립니다.
- **🏠 홈 버튼** — 하단 바에서 브라우저 첫 화면으로 바로 돌아갑니다.
- **EN 버튼** — 주소·검색창에 한글로 친 검색어를 ML Kit 온디바이스 번역으로 영어로 바꿔 같은 칸에 넣어 줍니다(그대로 Go).
- **영상 감지 보강** — `master.m3u8`, `mime=video`, 쿼리로 확장자를 숨긴 mp4/m3u8 까지 감지하고, YouTube/Vimeo 임베드처럼 파일 하나로 저장할 수 없는 영상은 이유를 알려 줍니다.

## 기능

### 1. 광고 · 팝업 · 리다이렉트 차단
- `shouldInterceptRequest` 에서 광고/트래커/말버타이징 도메인 목록과 경로 패턴으로 차단 (차단 시 빈 응답)
- 링크 단축/광고 게이트웨이(`clk.sh`, `ouo.io`, `exe.io`, `cuty.io`, `shrinkme`, `fc.lc`, `linkvertise`, `adf.ly`, `gplinks`, `monetag`, `a-ads` …) 차단 + `url=` 파라미터에서 실제 주소 복원
- `window.open` 후킹 + `onCreateWindow` 차단으로 팝업/팝언더 차단, `target=_blank` 링크는 현재 창에서 열기
- 주입 스크립트가 화면을 덮는 광고 레이어의 `pointer-events` 를 제거
- `intent://`, `market://`, `tel:` 등 외부 앱 강제 이동 차단
- **외부 이동 차단**: 다른 사이트로 이동할 때 대상 호스트를 보여 주고 허용 여부를 묻습니다. 실제 파일 호스트와 "항상 허용"한 사이트는 통과합니다.
- 상단 🛡 배지에 차단 건수 표시

### 2. 영상 감지 · 다운로드
- 확장자 없는 재생목록은 응답 앞부분을 읽어 `#EXTM3U` 로 확인 (`StreamProbe`)
- `shouldInterceptRequest` 의 URL 과 페이지에 주입한 JS(`<video>`, `<source>`, Resource Timing, fetch/XHR 후킹)로 `.mp4` / `.webm` / `.m3u8` / `.mpd` 탐지 (URL 중복 제거, 4초 미만 광고 클립 제외)
- 상단 ⬇ 아이콘에 감지 개수 배지, 누르면 목록 다이얼로그
- MP4/WEBM: `DownloadManager` 로 `Download/` 에 저장 (Referer · User-Agent · Cookie 헤더 포함 → 403 방지)
- HLS(.m3u8): 포그라운드 서비스에서 마스터 플레이리스트의 최고 대역폭 변형 선택 → 조각 내려받기 → AES-128 복호화 → 하나의 파일(.ts/.mp4)로 합쳐 MediaStore `Download/` 에 저장, 알림에 진행률 표시
- `onShowCustomView` / `onHideCustomView` 로 HTML5 영상 전체 화면 재생
- YouTube/Vimeo 임베드는 조각·암호화 스트림이라 저장 불가 → 저장 목록 대신 안내

### 3. 번역 (키 불필요)
- 하단 바: ◀ 뒤로 · ▶ 앞으로 · ↻ 새로고침 · 🏠 홈 · ★ 즐겨찾기 · **🌐한** 페이지 번역 · **EN** 검색어 한→영
- 페이지의 보이는 텍스트 노드를 JS 로 모아 `@JavascriptInterface` 로 전달, **Google ML Kit 온디바이스 번역**으로 한국어 변환 후 원래 위치에 그대로 치환
- 언어는 `com.google.mlkit:language-id` 로 자동 감지 (영어·일본어·중국어 등 → 한국어). API 키나 서버가 필요 없습니다.
- 한 번 더 누르면 원문 복원
- EN 버튼은 주소창의 한글(없으면 클립보드의 한글)을 한국어→영어 모델로 번역해 주소창에 넣고 클립보드에도 복사합니다

## 빌드

GitHub Actions(`.github/workflows/build.yml`)가 `main` push 마다 **고정 서명 키로 서명한 release APK** 를 빌드해 Release 에 올립니다.

```
gradle assembleRelease
```

서명 키는 저장소 Secrets(`SIGNING_KEY_BASE64`·`SIGNING_ALIAS`·`SIGNING_STORE_PASS`·`SIGNING_KEY_PASS`)에서 읽습니다. 키가 없는 로컬 빌드에서는 debug 키로 서명합니다(업데이트 설치 불가).

## 요구 사항
- Android 10 (API 29) 이상
- 첫 번역 시 해당 언어 번역 모델을 내려받습니다(수십 MB, Wi-Fi 권장)

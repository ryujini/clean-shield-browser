# 클린 브라우저 (Clean Shield Browser)

광고·팝업·강제 이동을 막고, 영상은 내려받고, 페이지는 한 번에 한국어로 바꾸는 안드로이드 브라우저입니다.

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

GitHub Actions(`.github/workflows/build.yml`)가 `main` push 마다 debug APK 를 빌드하고 Release 에 올립니다.

```
gradle assembleDebug
```

## 요구 사항
- Android 10 (API 29) 이상
- 첫 번역 시 해당 언어 번역 모델을 내려받습니다(수십 MB, Wi-Fi 권장)

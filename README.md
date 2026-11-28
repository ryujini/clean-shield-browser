# 클린 브라우저 (Clean Shield Browser)

광고·팝업·강제 이동을 막고, 영상은 내려받고, 페이지는 한 번에 한국어로 바꾸는 안드로이드 브라우저입니다.

## v1.1.0 새 기능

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
- EN 버튼은 주소창의 한글을 한국어→영어 모델로 번역해 그 자리에 넣습니다

## 빌드

GitHub Actions(`.github/workflows/build.yml`)가 `main` push 마다 debug APK 를 빌드하고 Release 에 올립니다.

```
gradle assembleDebug
```

## 요구 사항
- Android 10 (API 29) 이상
- 첫 번역 시 해당 언어 번역 모델을 내려받습니다(수십 MB, Wi-Fi 권장)

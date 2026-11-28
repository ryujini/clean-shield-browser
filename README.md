# 클린 브라우저 (Clean Shield Browser)

광고·팝업·강제 이동을 막고, 영상은 내려받고, 페이지는 한 번에 한국어로 바꾸는 안드로이드 브라우저입니다.

## 기능

### 1. 광고 · 팝업 · 리다이렉트 차단
- `shouldInterceptRequest` 에서 광고/트래커/말버타이징 도메인 목록과 경로 패턴으로 차단 (차단 시 빈 응답)
- `window.open` 후킹 + `onCreateWindow` 차단으로 팝업/팝언더 차단, `target=_blank` 링크는 현재 창에서 열기
- `intent://`, `market://`, `tel:` 등 외부 앱 강제 이동 차단
- **외부 이동 차단(리다이렉트 방어)** 옵션: 사용자가 누르지 않았는데(제스처 없음) 다른 사이트로 이동하거나 리다이렉트 체인으로 튕길 때 막고, "광고 · 외부 이동 차단됨" 다이얼로그에서 **한 번만 허용** 가능
- 상단 🛡 배지에 차단 건수 표시

### 2. 영상 감지 · 다운로드
- `shouldInterceptRequest` 의 URL 과 페이지에 주입한 JS(`<video>`, `<source>`, Resource Timing, fetch/XHR 후킹)로 `.mp4` / `.webm` / `.m3u8` / `.mpd` 탐지 (URL 중복 제거, 4초 미만 광고 클립 제외)
- 상단 ⬇ 아이콘에 감지 개수 배지, 누르면 목록 다이얼로그
- MP4/WEBM: `DownloadManager` 로 `Download/` 에 저장 (Referer · User-Agent · Cookie 헤더 포함 → 403 방지)
- HLS(.m3u8): 포그라운드 서비스에서 마스터 플레이리스트의 최고 대역폭 변형 선택 → 조각 내려받기 → AES-128 복호화 → 하나의 파일(.ts/.mp4)로 합쳐 MediaStore `Download/` 에 저장, 알림에 진행률 표시
- `onShowCustomView` / `onHideCustomView` 로 HTML5 영상 전체 화면 재생

### 3. 한국어 번역 (키 불필요)
- 하단 바: ◀ 뒤로 · ▶ 앞으로 · ↻ 새로고침 · ★ 즐겨찾기 · **🌐 한**
- 페이지의 보이는 텍스트 노드를 JS 로 모아 `@JavascriptInterface` 로 전달, **Google ML Kit 온디바이스 번역**으로 한국어 변환 후 원래 위치에 그대로 치환
- 언어는 `com.google.mlkit:language-id` 로 자동 감지 (영어·일본어·중국어 등 → 한국어). API 키나 서버가 필요 없습니다.
- 한 번 더 누르면 원문 복원

## 빌드

GitHub Actions(`.github/workflows/build.yml`)가 `main` push 마다 debug APK 를 빌드하고 Release 에 올립니다.

```
gradle assembleDebug
```

## 요구 사항
- Android 10 (API 29) 이상
- 첫 번역 시 해당 언어 번역 모델을 내려받습니다(수십 MB, Wi-Fi 권장)

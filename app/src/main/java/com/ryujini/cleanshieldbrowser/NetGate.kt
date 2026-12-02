package com.ryujini.cleanshieldbrowser

import android.content.Context

/**
 * 🌐 외부 인터넷 연결 허용 (v2.3.0, 공통 요구사항 1).
 *
 * 기본값은 켜짐(ON)입니다. 설정에서 끄면 이 앱은 **밖으로 나가는 모든 연결**을 하지 않습니다.
 *  - 웹페이지·검색·이미지·영상 주소 열기 (WebView)
 *  - 새 버전 확인·내려받기 (Updater · UpdateDownloadService)
 *  - AI 채팅·본문 요약·읽어 주기(Edge 음성)·번역 (Gemini · Edge · Pollinations)
 *  - 영상·파일 내려받기 (DownloadService · RangeDownloader · StreamProbe)
 *  - 무료 VPN (VpnService) — 끄는 순간 연결도 끊습니다.
 *
 * 반대로 **기기 안에 있는 것**은 그대로 됩니다.
 *  - 이미 받아 둔 파일의 다운로드 탐색기 · 내장 영상 플레이어
 *  - 설정 · 즐겨찾기 · 첫 화면 · 탭 (첫 화면은 앱 안에서 그리는 HTML)
 *
 * 이 값 하나만 보게 해 두어, 기능을 더할 때 빠뜨리지 않도록 했습니다.
 */
object NetGate {

    /** 설정 값 이름 (prefs 파일은 앱 전체가 쓰는 `clean_shield`). */
    const val PREF_ALLOW = "allow_internet"

    /** 앱이 쓰는 설정 파일 이름. */
    const val PREFS = "clean_shield"

    /** 지금 외부 인터넷을 쓸 수 있는지. 값을 읽지 못하면 켜짐으로 봅니다(앱이 멈추지 않게). */
    fun allowed(context: Context?): Boolean {
        if (context == null) return true
        return try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(PREF_ALLOW, true)
        } catch (t: Throwable) {
            true
        }
    }

    fun setAllowed(context: Context?, on: Boolean) {
        if (context == null) return
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(PREF_ALLOW, on)
                .apply()
        } catch (t: Throwable) {
        }
    }

    /**
     * WebView 안에서 열 수 있는 주소인지.
     * 인터넷이 꺼져 있으면 http/https 는 모두 막고, 앱이 스스로 만든 첫 화면
     * (`https://appassets.androidplatform.net`, `data:`, `about:`, `file:`)만 통과시킵니다.
     */
    fun canOpenWeb(context: Context?, url: String?): Boolean {
        if (url.isNullOrBlank()) return true
        if (allowed(context)) return true
        val lower = url.lowercase()
        return lower.startsWith("data:") || lower.startsWith("about:") ||
            lower.startsWith("file:") || lower.startsWith("javascript:") ||
            lower.startsWith(ASSET_ORIGIN)
    }

    /** 앱이 글꼴·첫 화면을 내주는 앱 안 주소 (MainActivity 의 ASSET_ORIGIN 과 같습니다). */
    private const val ASSET_ORIGIN = "https://appassets.androidplatform.net/assets/"

    /** 꺼져 있을 때 화면에 보여 줄 안내 (첫 화면 대신 그립니다). */
    fun blockedPageHtml(dark: Boolean): String {
        val bg = if (dark) "#12161d" else "#ffffff"
        val fg = if (dark) "#e6e9ef" else "#1b2130"
        val soft = if (dark) "#9aa4b2" else "#5a6577"
        val accent = if (dark) "#7fb3ff" else "#2563eb"
        return "<!doctype html><html lang=\"ko\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<title>인터넷 연결 꺼짐</title></head>" +
            "<body style=\"margin:0;padding:32px 22px;background:$bg;color:$fg;" +
            "font-family:-apple-system,'Malgun Gothic',sans-serif;line-height:1.6\">" +
            "<div style=\"font-size:42px;margin-bottom:14px\">🌐</div>" +
            "<h2 style=\"font-size:19px;margin:0 0 10px\">외부 인터넷 연결이 꺼져 있어요</h2>" +
            "<p style=\"font-size:14px;color:$soft;margin:0 0 18px\">" +
            "설정에서 <b>🌐 외부 인터넷 연결 허용</b>을 켜면 다시 열립니다.<br>" +
            "켜기 전에도 이미 받아 둔 파일은 <b>⬇ 다운로드 탐색기</b>와 내장 플레이어에서 그대로 볼 수 있어요.<br>" +
            "위쪽 <b style=\"color:$accent\">🛡</b> 를 누르면 설정이 열립니다.</p></body></html>"
    }

    /**
     * 내려받기·전송처럼 오래 걸리는 일이 왜 멈췄는지 알려 주는 한 줄.
     * (여러 곳에서 같은 문구를 쓰도록 한 곳에 둡니다.)
     */
    fun offMessage(): String = "외부 인터넷 연결이 꺼져 있어요. 🛡 설정에서 켜 주세요"
}

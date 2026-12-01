package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebResourceResponse
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit

/**
 * 유튜브 재생 페이지의 HTML 을 앱이 대신 받아, **광고가 보이기 전에** 손보는 곳
 * (v2.2.4, 요구사항 3).
 *
 * 왜 필요한가: 유튜브는 페이지를 열 때 HTML 안에 `ytInitialPlayerResponse`(이 영상을 어떻게
 * 튼다)를 직접 적어 보냅니다. v2.2.3 까지는 페이지가 시작된 뒤 스크립트로 이 값을 고쳤지만,
 * 그 전에 이미 파싱된 값으로 광고 오버레이가 한 번 떴다가 지워지는 **깜발임**이 보였습니다.
 *
 * 이제 [shouldServe] 가 참인 요청(재생 페이지 문서)만 앱이 직접 받아
 *  - 초기 재생 정보에서 `adPlacements`·`playerAds`·`adSlots` 를 지우고([YouTubeAdJson]),
 *  - 광고 숨김 CSS 를 `<head>` 앞에 넣은 뒤([YouTubeAdJson.injectEarlyStyle])
 * WebView 에 돌려줍니다. 첫 화면이 그려지기 전에 이미 광고가 사라져 있으므로 아무것도
 * 번쩍이지 않습니다.
 *
 * 실패하면(응답 코드·모양이 다르거나 내용이 HTML 이 아니면) **null 을 돌려주어** WebView 가
 * 평소처럼 직접 받게 합니다. 광고 차단 때문에 페이지가 안 열리는 일은 없습니다.
 */
object YouTubePage {

    /** 이 크기를 넘는 HTML 은 손대지 않고 그대로 흘려보냅니다 (메모리 보호). */
    const val MAX_HTML_BYTES = 6 * 1024 * 1024

    /** 화면이 안 떴을 때 HTML 손질을 잠시 쉬게 하는 시간. */
    const val PAUSE_MS = 60 * 60 * 1000L

    private const val PREF_PAUSED_UNTIL = "yt_html_rewrite_off_until"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /** 광고를 지우는 대상인 요청인지 — GET + 메인 문서 + 유튜브 재생 페이지. */
    fun shouldServe(url: String, method: String, isForMainFrame: Boolean, enabled: Boolean): Boolean {
        if (!enabled) return false
        if (!method.equals("GET", true)) return false
        if (!isForMainFrame) return false
        return AdBlocker.isYouTubePageDocument(url)
    }

    /**
     * HTML 손질을 잠시 꺼 두었는지 (v2.2.4).
     * 앱이 대신 받은 화면이 안 뜨면 [disableForAWhile] 이 1시간 동안 꺼 두어, 그동안은
     * WebView 가 평소처럼 직접 받습니다. 유튜브를 못 보게 되는 일을 막는 안전장치입니다.
     */
    fun isDisabled(context: Context): Boolean {
        return try {
            val until = context.getSharedPreferences("clean_shield", Context.MODE_PRIVATE)
                .getLong(PREF_PAUSED_UNTIL, 0L)
            System.currentTimeMillis() < until
        } catch (t: Throwable) {
            false
        }
    }

    /** 1시간 동안 HTML 손질을 쉬게 합니다. */
    fun disableForAWhile(context: Context) {
        try {
            context.getSharedPreferences("clean_shield", Context.MODE_PRIVATE).edit()
                .putLong(PREF_PAUSED_UNTIL, System.currentTimeMillis() + PAUSE_MS)
                .apply()
        } catch (t: Throwable) {
        }
    }

    /**
     * 응답 헤더에서 MIME 형식만 꺼냅니다 (`text/html; charset=utf-8` → `text/html`).
     * HTML 이 아니면 광고를 지울 필요도 없으므로 빈 문자열을 돌려줍니다.
     */
    fun htmlMime(contentType: String?): String {
        val type = (contentType ?: "").lowercase().trim()
        if (type.isEmpty()) return "text/html"
        if (!type.startsWith("text/html")) return ""
        return "text/html"
    }

    /**
     * 페이지를 직접 받아 광고를 지운 응답을 만듭니다. 실패하면 null(평소대로 WebView 가 받음).
     *
     * @param userAgent WebView 가 쓰는 브라우저 이름 — 유튜브가 이 값으로 모바일/데스크톱
     *        화면을 고르므로, 다른 값으로 받으면 페이지 모양이 달라집니다.
     */
    fun fetch(
        url: String,
        userAgent: String,
        cookie: String?,
        css: String = Scripts.YOUTUBE_AD_CSS
    ): WebResourceResponse? {
        if (url.isEmpty()) return null
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent.ifBlank { "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36" })
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "ko-KR,ko;q=0.9,en;q=0.8")
        if (!cookie.isNullOrBlank()) {
            try {
                builder.header("Cookie", cookie)
            } catch (t: Throwable) {
            }
        }
        return try {
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body ?: return null
                val type = htmlMime(response.header("Content-Type"))
                if (type.isEmpty()) return null
                val length = body.contentLength()
                if (length > MAX_HTML_BYTES) return null
                val bytes = body.bytes()
                if (bytes.isEmpty() || bytes.size > MAX_HTML_BYTES) return null
                val html = String(bytes, Charsets.UTF_8)
                val cleaned = YouTubeAdJson.stripPageHtml(html, css)
                val out = cleaned.toByteArray(Charsets.UTF_8)
                val headers = HashMap<String, String>()
                headers["Content-Type"] = "text/html; charset=utf-8"
                headers["Cache-Control"] = "no-store"
                WebResourceResponse(type, "utf-8", 200, "OK", headers, ByteArrayInputStream(out))
            }
        } catch (t: Throwable) {
            null
        }
    }

    /** WebView 의 쿠키를 그대로 붙여 받기 위한 도우미. (실패해도 null 로 넘어갑니다.) */
    fun cookieFor(url: String): String? {
        return try {
            CookieManager.getInstance().getCookie(url)
        } catch (t: Throwable) {
            null
        }
    }
}

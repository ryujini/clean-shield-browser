package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.3.4 사용자 실기기 오류 2건의 재발 방지 (SM-A566S · Android 17).
 *
 * 1) `shouldInterceptRequest` 는 Chromium 의 백그라운드 스레드(ThreadPoolForeg)에서 불립니다.
 *    그 안에서 `webView.url`(WebView.getUrl) 같은 WebView 메서드를 부르면
 *    `RuntimeException: A WebView method was called on thread 'ThreadPoolForeg'` 로 즉시 죽었습니다.
 * 2) 유튜브에서 WebView 상태(`WEBVIEW_CHROMIUM_STATE`)가 704KB 까지 커져, 화면 상태를 시스템에
 *    넘기는 순간 `TransactionTooLargeException` 으로 죽었습니다.
 */
class CrashFixV234Test {

    private val main: String by lazy {
        File(
            listOf(File("src/main"), File("app/src/main")).first { it.isDirectory },
            "java/com/ryujini/cleanshieldbrowser/MainActivity.kt"
        ).readText()
    }

    /** shouldInterceptRequest 본체만 잘라 냅니다(다른 곳의 WebView 사용과 섞이지 않게). */
    private fun interceptorBody(): String {
        val start = main.indexOf("private fun interceptRequest(")
        assertTrue("shouldInterceptRequest 본체를 찾지 못했습니다", start >= 0)
        val end = main.indexOf("override fun shouldOverrideUrlLoading", start)
        assertTrue("본체의 끝을 찾지 못했습니다", end > start)
        return main.substring(start, end)
    }

    @Test
    fun theInterceptorNeverCallsAWebViewMethod() {
        val body = interceptorBody()
        assertFalse("webView 필드를 건드리면 안 됩니다", body.contains("webView"))
        assertFalse("isYouTubePage() 는 webView.url 을 읽습니다", body.contains("isYouTubePage()"))
        assertFalse("getUrl 을 직접 부르면 안 됩니다", body.contains("getUrl"))
        assertFalse("WebView 의 url 속성을 읽으면 안 됩니다", body.contains(".url ?:"))
    }

    @Test
    fun theInterceptorUsesTheThreadSafePageSnapshot() {
        val body = interceptorBody()
        assertTrue(
            "화면 쪽이 적어 둔 주소 사본만 읽습니다",
            body.contains("isYouTubeRequestPage(request)")
        )
        assertTrue("interceptorPageUrl 은 @Volatile 사본입니다", main.contains("@Volatile\n    private var interceptorPageUrl"))
        assertTrue(
            "pageUrl 이 바뀔 때 사본도 함께 바뀝니다",
            main.contains("field = value\n            interceptorPageUrl = value")
        )
    }

    @Test
    fun theJudgementOnlyReadsStrings() {
        // 화면 주소 사본으로 유튜브인지
        assertTrue(AdBlocker.isYouTubeRequestPage("https://m.youtube.com/watch?v=abc", null))
        // 페이지 주소가 비어 있으면 Referer 로 가립니다.
        assertTrue(AdBlocker.isYouTubeRequestPage("", "https://www.youtube.com/watch?v=abc"))
        assertFalse("다른 사이트", AdBlocker.isYouTubeRequestPage("https://tvmon1.com/x", null))
        assertFalse("아무 단서도 없음", AdBlocker.isYouTubeRequestPage("", null))
        assertFalse("Referer 도 다른 사이트", AdBlocker.isYouTubeRequestPage("https://a.com", "https://b.com"))
    }

    @Test
    fun savingStateCannotBlowPastTheBinderLimit() {
        assertTrue("상태 크기를 재어 봅니다", main.contains("savedStateSizeBytes(outState)"))
        assertTrue("한도를 넘으면 WebView 상태를 걷어 냅니다", main.contains("removeWebViewState(outState)"))
        assertTrue("걷어 냈다는 표시를 남깁니다", main.contains("KEY_WEBVIEW_STATE_PRUNED"))
        assertTrue("한도는 시스템 Binder 한도보다 넉넉히 작습니다", main.contains("MAX_SAVED_STATE_BYTES = 500_000"))
        assertTrue("걷어 낸 뒤에는 주소로 다시 엽니다", main.contains("loadSavedActiveTab(savedInstanceState)"))
    }

    @Test
    fun everyTabStopsSavingItsOwnHierarchyState() {
        assertTrue("탭 WebView 는 상태 자동 저장을 끕니다", main.contains("isSaveEnabled = false"))
        assertTrue("부모를 통한 저장도 끕니다", main.contains("isSaveFromParentEnabled = false"))
    }
}

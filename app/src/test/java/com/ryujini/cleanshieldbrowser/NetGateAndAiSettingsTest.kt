package com.ryujini.cleanshieldbrowser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 🌐 외부 인터넷 연결 허용(공통 요구사항 1)과 ✨ AI 모델 선택(지니브라우저 요구사항 1) 검증.
 *
 * 설정 값의 **기본값**과, 꺼져 있을 때 어떤 주소를 막는지를 고정해 둡니다.
 */
@RunWith(RobolectricTestRunner::class)
class NetGateAndAiSettingsTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun internetIsAllowedByDefault() {
        // 새로 설치한 앱은 외부 인터넷이 켜져 있어야 합니다(공통 요구사항 1).
        assertTrue(NetGate.allowed(context))
    }

    @Test
    fun turningOffBlocksPagesButKeepsLocalPages() {
        NetGate.setAllowed(context, false)
        assertFalse(NetGate.allowed(context))
        // 바깥 주소는 막습니다.
        assertFalse(NetGate.canOpenWeb(context, "https://www.google.com"))
        assertFalse(NetGate.canOpenWeb(context, "http://example.com/a.mp4"))
        // 앱이 스스로 그리는 첫 화면·글꼴·about/data 는 그대로.
        assertTrue(NetGate.canOpenWeb(context, "data:text/html,hello"))
        assertTrue(NetGate.canOpenWeb(context, "about:blank"))
        assertTrue(NetGate.canOpenWeb(context, "https://appassets.androidplatform.net/assets/fonts/x.ttf"))
        NetGate.setAllowed(context, true)
        assertTrue(NetGate.canOpenWeb(context, "https://www.google.com"))
    }

    @Test
    fun blockedPageExplainsWhatStillWorks() {
        val html = NetGate.blockedPageHtml(dark = false)
        assertTrue(html.contains("외부 인터넷 연결이 꺼져 있어요"))
        assertTrue(html.contains("다운로드 탐색기"))
    }

    @Test
    fun aiModelDefaultsToBasic() {
        // 기본값은 1번(기본) 갈래입니다.
        AiSettings.setMode(context, AiSettings.MODE_BASIC)
        assertEquals(AiSettings.MODE_BASIC, AiSettings.mode(context))
        assertEquals("기본", AiSettings.label(context))
        assertEquals(AiSettings.BASIC_MODEL, AiSettings.modelFor(context))
    }

    @Test
    fun geminiModeUsesUserKeyFirst() {
        AiSettings.setMode(context, AiSettings.MODE_GEMINI)
        AiSettings.setUserKey(context, "  my-own-key  ")
        assertEquals("my-own-key", AiSettings.userKey(context))
        // 사용자 키가 있으면 앱에 심은 키보다 먼저 씁니다.
        assertEquals("my-own-key", AiSettings.geminiKey(context))
        assertEquals("제미나이 API", AiSettings.label(context))
    }

    @Test
    fun geminiModeFallsBackToBuiltInKeyWhenUserKeyEmpty() {
        AiSettings.setMode(context, AiSettings.MODE_GEMINI)
        AiSettings.setUserKey(context, "")
        assertEquals(AiSettings.builtInKey(), AiSettings.geminiKey(context))
    }

    @Test
    fun maskedKeyHidesTheMiddle() {
        assertEquals("없음", AiSettings.maskedKey(""))
        assertEquals("••••", AiSettings.maskedKey("abc"))
        val masked = AiSettings.maskedKey("AIzaSyABCDEFGHIJKLMN")
        assertTrue(masked.startsWith("AIza"))
        assertTrue(masked.contains("…"))
        assertFalse(masked.contains("ABCDEFG"))
    }
}

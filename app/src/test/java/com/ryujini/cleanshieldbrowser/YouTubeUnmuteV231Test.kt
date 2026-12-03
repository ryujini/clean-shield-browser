package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 대기열로 넘어간 다음 영상의 **음소거 해제** (v2.3.1).
 *
 * 유튜브는 자동재생 정책 때문에 새 영상을 음소거로 틀고 "음소거 해제" 배너를 띄웁니다.
 * v2.3.0 스크립트는 `!v.paused && !v.ended` 이면 바로 끝나, 음소거된 채 재생만 시작되면
 * 소리가 나지 않았습니다. 이 테스트는 그 조기 종료가 사라지고, 음소거를 푸는 코드가
 * 스크립트 안에 실제로 들어 있는지 글자로 확인합니다.
 */
class YouTubeUnmuteV231Test {

    private val js = Scripts.YT_AUTOPLAY

    @Test
    fun theEarlyExitThatSkippedUnmutingIsGone() {
        assertFalse(
            "재생 중이면 바로 끝나던 조건이 남아 있으면 음소거를 풀 수 없습니다",
            js.contains("if(!v.paused && !v.ended) return;")
        )
    }

    @Test
    fun theScriptActuallyUnmutesTheVideo() {
        assertTrue("영상의 음소거를 직접 풉니다", js.contains("v.muted = false"))
        assertTrue("볼륨이 0 이면 되돌립니다", js.contains("v.volume = 1.0"))
        assertTrue("음소거가 풀렸는지 확인합니다", js.contains("v.muted === false"))
        assertTrue("재생 중이어도 확인을 이어 갑니다", js.contains("soundOn"))
    }

    @Test
    fun theYouTubeUnmuteBannerIsClicked() {
        assertTrue("데스크톱 배너", js.contains(".ytp-unmute"))
        assertTrue("모바일 음소거 단추", js.contains(".ytm-mute-button"))
        assertTrue("한국어 안내 단추", js.contains("음소거 해제"))
        assertTrue("영어 안내 단추", js.contains("Tap to unmute"))
        assertTrue("이미 소리가 나는 단추는 누르지 않습니다", js.contains("if(!explicit && !muted) continue;"))
    }

    @Test
    fun theUserStillOwnsTheMuteButton() {
        assertTrue("사용자가 화면을 건드렸는지 봅니다", js.contains("userTouched"))
        assertTrue("건드린 뒤에는 음소거를 되돌리지 않습니다", js.contains("if(userTouched) return false;"))
    }

    @Test
    fun adsAreStillLeftAlone() {
        assertTrue("광고 중에는 손대지 않습니다", js.contains("adShowing"))
        assertTrue("시도 횟수를 제한합니다", js.contains("tries < 40"))
        assertFalse("무한 반복하지 않습니다", js.contains("while(true)"))
    }
}

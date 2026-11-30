package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v2.2.1 배포 확인 (요구사항 5).
 *
 * 앱 안에서 보이는 버전(`🛡 설정` 맨 아래)과 설치된 APK 의 버전이 맞아야, 사용자가 새 판을
 * 제대로 설치했는지 알 수 있습니다. versionCode 는 반드시 올라가야 덮어 설치됩니다.
 */
class VersionV221Test {

    @Test
    fun versionNameIs221() {
        assertEquals("2.2.1", BuildConfig.VERSION_NAME)
    }

    @Test
    fun versionCodeMovedPastThePinkIconBuild() {
        assertEquals(23, BuildConfig.VERSION_CODE)
    }
}

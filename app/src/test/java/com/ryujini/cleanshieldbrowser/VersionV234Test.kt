package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v2.3.4 배포 확인.
 *
 * 앱 안에서 보이는 버전(`🛡 설정` 맨 아래)과 설치된 APK 의 버전이 맞아야, 사용자가 새 판을
 * 제대로 설치했는지 알 수 있습니다. versionCode 는 반드시 올라가야 덮어 설치됩니다.
 * v2.3.4 는 v2.3.3(31) 위에 덮어 설치되어야 하므로 32 입니다.
 */
class VersionV234Test {

    @Test
    fun versionNameIs234() {
        assertEquals("2.3.4", BuildConfig.VERSION_NAME)
    }

    @Test
    fun versionCodeMovedPastThe233Build() {
        assertEquals(32, BuildConfig.VERSION_CODE)
    }
}

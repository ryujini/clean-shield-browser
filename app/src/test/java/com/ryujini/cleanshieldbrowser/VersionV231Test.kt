package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v2.3.1 배포 확인.
 *
 * 앱 안에서 보이는 버전(`🛡 설정` 맨 아래)과 설치된 APK 의 버전이 맞아야, 사용자가 새 판을
 * 제대로 설치했는지 알 수 있습니다. versionCode 는 반드시 올라가야 덮어 설치됩니다.
 * v2.3.1 은 v2.3.0(28) 위에 덮어 설치되어야 하므로 29 입니다.
 */
class VersionV231Test {

    @Test
    fun versionNameIs231() {
        assertEquals("2.3.1", BuildConfig.VERSION_NAME)
    }

    @Test
    fun versionCodeMovedPastThe230Build() {
        assertEquals(29, BuildConfig.VERSION_CODE)
    }
}

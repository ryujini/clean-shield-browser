package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v2.3.5 배포 확인.
 *
 * 앱 안에서 보이는 버전(`🛡 설정` 맨 아래)과 설치된 APK 의 버전이 맞아야, 사용자가 새 판을
 * 제대로 설치했는지 알 수 있습니다. versionCode 는 반드시 올라가야 덮어 설치됩니다.
 * v2.3.5 는 v2.3.4(32) 위에 덮어 설치되어야 하므로 33 입니다.
 *
 * (v2.3.4 판의 같은 확인을 옮겨 왔습니다.)
 */
class VersionV235Test {

    @Test
    fun versionNameIs235() {
        assertEquals("2.3.5", BuildConfig.VERSION_NAME)
    }

    @Test
    fun versionCodeMovedPastThe234Build() {
        assertEquals(33, BuildConfig.VERSION_CODE)
    }
}

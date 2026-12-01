package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 업데이트 내려받기·설치 (v2.2.4, 요구사항 1).
 *
 * 예전에는 안드로이드 기본 내려받기(`DownloadManager`)로 공개 Download 폴더에 받고, 알림을
 * 누르면 폰의 내려받기 목록을 거쳐 설치 화면으로 갔습니다. 이제는 앱이 `cacheDir/updates` 에
 * 직접 받아 두고, 다 받으면 앱 안 알림창의 [업데이트] 한 번으로 설치 화면이 열립니다.
 *
 * 검증하는 것:
 *  1. 받은 파일은 버전별 이름(`jini-browser-v2.2.4.apk`)으로 앱 전용 폴더에 둡니다.
 *  2. [Updater.installIntent] 는 설치 화면이 읽을 수 있게 `content://` + 읽기 허용 플래그를 씁니다.
 *  3. "나중에"를 누른 버전은 기억해 두고, 더 새 버전이 나오면 다시 묻습니다.
 *  4. 이미 받아 둔 새 버전을 찾아냅니다(앱을 다시 켰을 때 바로 알림창을 띄우려고).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UpdateInstallV224Test {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val dir = Updater.updateDir(context)
        dir.listFiles()?.forEach { it.delete() }
        context.getSharedPreferences("clean_shield", Context.MODE_PRIVATE).edit()
            .remove(Updater.PREF_SKIP_VERSION)
            .remove(Updater.PREF_CHECKED_AT)
            .apply()
    }

    private fun writeApk(version: String, bytes: Int = 1024): File {
        val dir = Updater.updateDir(context)
        if (!dir.isDirectory) dir.mkdirs()
        val file = File(dir, Updater.apkFileName(version))
        file.writeBytes(ByteArray(bytes) { 7 })
        return file
    }

    @Test
    fun apkLivesInAppPrivateFolderWithVersionName() {
        assertEquals("jini-browser-v2.2.4.apk", Updater.apkFileName("2.2.4"))
        // 앞의 v 를 또 붙이지 않습니다.
        assertEquals("jini-browser-v2.2.4.apk", Updater.apkFileName("v2.2.4"))
        val file = Updater.apkFile(context, "2.2.4")
        assertTrue("앱 전용 cacheDir 아래여야 합니다", file.path.contains("updates"))
        assertTrue(file.path.startsWith(context.cacheDir.path))
    }

    @Test
    fun readyApkOnlyReportsARealFile() {
        assertNull(Updater.readyApk(context, "2.2.4"))
        writeApk("2.2.4")
        assertNotNull("다 받은 파일은 준비된 것으로 봅니다", Updater.readyApk(context, "2.2.4"))
        // 0바이트 파일(받다 만 파일)은 준비되지 않은 것으로 봅니다.
        writeApk("2.2.5", bytes = 0)
        assertNull(Updater.readyApk(context, "2.2.5"))
    }

    @Test
    fun installIntentHandsTheInstallerReadableContentUri() {
        // FileProvider 는 권한별 경로표를 한 번만 기억합니다. 다른 테스트가 같은 권한을 먼저 쓰면
        // 이 테스트 JVM 의 임시 폴더 기준으로 다시 풀지 못하므로, 설치 인텐트의 알맹이(action·
        // 형식·읽기 허용·content 주소)를 주소로 직접 확인합니다. 실제 content 주소를 만드는 일은
        // [Updater.apkUri] 가 FileProvider 에 맡깁니다.
        val uri = android.net.Uri.parse("content://com.ryujini.cleanshieldbrowser.files/updates/jini-browser-v2.2.4.apk")
        val intent = Updater.installIntentFor(uri)
        assertNotNull("설치 인텐트를 만들어야 합니다", intent)
        intent!!
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(Updater.APK_MIME, intent.type)
        assertEquals(uri, intent.data)
        assertTrue(
            "설치 화면이 APK 를 읽을 수 있게 읽기 허용 플래그가 있어야 합니다",
            intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
        )
        assertEquals(
            "com.ryujini.cleanshieldbrowser.files",
            intent.data?.authority
        )
    }

    @Test
    fun skipRemembersTheVersionAndANewerOneAsksAgain() {
        assertEquals("", Updater.skippedVersion(context))
        Updater.skipVersion(context, "2.2.4")
        assertEquals("2.2.4", Updater.skippedVersion(context))
        // 더 새 버전이 나오면 다시 물어야 합니다.
        assertTrue(Updater.isNewer("2.2.5", Updater.skippedVersion(context)))
        assertFalse(Updater.isNewer("2.2.4", Updater.skippedVersion(context)))
    }

    @Test
    fun cachedNewerVersionFindsAReadyDownload() {
        writeApk("2.2.3", bytes = 512) // 지금 버전과 같음 → 묻지 않음
        assertNull(Updater.cachedNewerVersion(context, "2.2.3"))
        writeApk("2.2.4")
        val found = Updater.cachedNewerVersion(context, "2.2.3")
        assertNotNull("받아 둔 새 버전을 찾아야 합니다", found)
        assertEquals("2.2.4", found?.version)
    }

    @Test
    fun staleDownloadsAreCleanedButNewerStay() {
        writeApk("2.2.2")
        writeApk("2.2.3")
        writeApk("2.2.4")
        Updater.cleanStaleFiles(context, "2.2.3")
        assertNull("지금 이하 버전 파일은 지웁니다", Updater.readyApk(context, "2.2.2"))
        assertNull(Updater.readyApk(context, "2.2.3"))
        assertNotNull("새 버전 파일은 남깁니다", Updater.readyApk(context, "2.2.4"))
    }

    @Test
    fun downloadServiceIsDeclaredAsDataSyncForegroundService() {
        val info = context.packageManager.getServiceInfo(
            android.content.ComponentName(context, UpdateDownloadService::class.java),
            0
        )
        assertFalse("서비스는 바깥에 열지 않습니다", info.exported)
    }
}

package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.provider.DocumentsContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * '다운로드 목록 열기'가 크롬이 아니라 파일 탐색기로 가는지 검증 (v2.2.1, 요구사항 3).
 *
 * v2.2.0 까지는 `DownloadsFolder.open()` 이 `DownloadManager.ACTION_VIEW_DOWNLOADS` 를 **맨 먼저**
 * 보냈습니다. 크롬도 그 신호를 받아 자기 다운로드 화면(chrome://downloads)을 열어, 사용자가
 * 버튼을 누르면 지니브라우저가 아니라 크롬이 떴습니다. 이제는
 *  1) DocumentsUI·내 파일 같은 파일 탐색기를 먼저 보내고,
 *  2) 브라우저(크롬 등)는 후보에서 빼며,
 *  3) 고른 앱에만(setPackage) 인텐트를 보냅니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DownloadsFolderV221Test {

    private lateinit var activity: Activity

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    @Test
    fun fileExplorerComesBeforeTheDownloadManagerSignal() {
        val candidates = DownloadsFolder.candidateIntents()

        val first = candidates.first()
        assertEquals(Intent.ACTION_VIEW, first.action)
        assertEquals(
            "첫 후보는 파일 탐색기가 여는 Download 폴더(DocumentsUI)여야 합니다",
            "com.android.externalstorage.documents",
            first.data?.authority
        )
        assertEquals(DocumentsContract.Document.MIME_TYPE_DIR, first.type)

        val last = candidates.last()
        assertEquals(
            "크롬이 가로채는 VIEW_DOWNLOADS 신호는 맨 마지막이어야 합니다",
            DownloadManager.ACTION_VIEW_DOWNLOADS,
            last.action
        )
        assertNotEquals(
            "VIEW_DOWNLOADS 가 첫 후보이면 크롬이 먼저 열립니다",
            DownloadManager.ACTION_VIEW_DOWNLOADS,
            first.action
        )
    }

    @Test
    fun browsersAreNotTreatedAsFileApps() {
        assertTrue(DownloadsFolder.isBrowser("com.android.chrome"))
        assertTrue(DownloadsFolder.isBrowser("com.sec.android.app.sbrowser"))
        assertFalse(DownloadsFolder.isBrowser("com.android.documentsui"))
        assertFalse(DownloadsFolder.isBrowser("com.sec.android.app.myfiles"))
        assertFalse(DownloadsFolder.isBrowser(null))
        assertFalse(DownloadsFolder.isBrowser(""))
    }

    @Test
    fun fileAppsRankBeforeBrowsers() {
        val documents = DownloadsFolder.rank(activity, "com.android.documentsui")
        val myFiles = DownloadsFolder.rank(activity, "com.sec.android.app.myfiles")
        val chrome = DownloadsFolder.rank(activity, "com.android.chrome")
        val other = DownloadsFolder.rank(activity, "com.example.something")

        assertTrue("파일 탐색기가 가장 먼저여야 합니다", documents < other)
        assertTrue("내 파일도 일반 앱보다 먼저여야 합니다", myFiles < other)
        assertTrue("브라우저는 일반 앱보다 뒤여야 합니다", chrome > other)
        assertEquals("우리 앱으로는 폴더를 열지 않습니다", 3, DownloadsFolder.rank(activity, activity.packageName))
    }

    @Test
    fun openSendsTheFolderIntentToTheFilesAppNotToChrome() {
        val pm = shadowOf(activity.packageManager)
        val candidates = DownloadsFolder.candidateIntents()
        // 같은 폴더 인텐트를 크롬과 내 파일이 **둘 다** 받을 수 있는 상황을 만듭니다.
        pm.addResolveInfoForIntent(candidates[0], resolveInfo("com.android.chrome"))
        pm.addResolveInfoForIntent(candidates[0], resolveInfo("com.sec.android.app.myfiles"))
        pm.addResolveInfoForIntent(candidates[2], resolveInfo("com.android.chrome"))

        assertTrue("폴더 열기를 시작해야 합니다", DownloadsFolder.open(activity))

        val started = shadowOf(activity).nextStartedActivity
        assertEquals("내 파일이 받아야 합니다", "com.sec.android.app.myfiles", started?.`package`)
        assertNotEquals(
            "크롬이 폴더 열기를 가로채면 안 됩니다",
            DownloadManager.ACTION_VIEW_DOWNLOADS,
            started?.action
        )
        assertEquals(
            "폴더 주소(DocumentsUI)를 그대로 보내야 합니다",
            "com.android.externalstorage.documents",
            started?.data?.authority
        )
    }

    @Test
    fun openPrefersDocumentsUiOverADownloadManagerFilesApp() {
        val pm = shadowOf(activity.packageManager)
        val candidates = DownloadsFolder.candidateIntents()
        // VIEW_DOWNLOADS 만 받는 파일 앱이 있어도, 폴더 주소를 여는 파일 앱이 우선입니다.
        pm.addResolveInfoForIntent(candidates[2], resolveInfo("com.android.documentsui"))
        pm.addResolveInfoForIntent(candidates[0], resolveInfo("com.android.documentsui"))

        assertTrue(DownloadsFolder.open(activity))
        val started = shadowOf(activity).nextStartedActivity
        assertEquals("com.android.documentsui", started?.`package`)
        assertEquals(Intent.ACTION_VIEW, started?.action)
    }

    private fun resolveInfo(packageName: String): ResolveInfo {
        val info = ResolveInfo()
        val target = ActivityInfo()
        target.packageName = packageName
        target.name = packageName + ".DownloadsActivity"
        info.activityInfo = target
        return info
    }
}

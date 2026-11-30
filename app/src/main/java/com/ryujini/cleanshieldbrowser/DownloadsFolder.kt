package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.widget.Toast

/**
 * One tap from the browser to the phone's Downloads folder (v1.3.0 → v2.2.1).
 *
 * Android has no single intent that every phone answers for "open the Downloads folder", so
 * three routes are tried in order and the user only sees a plain explanation when none of them
 * answers:
 *
 * 1. The Storage Access Framework document URI for `primary:Download` - the folder the system
 *    files app (Samsung `내 파일`, Pixel `Files`, DocumentsUI) browses.
 * 2. A plain folder mime type on the Download directory, for file managers that only know
 *    `resource/folder`.
 * 3. `DownloadManager.ACTION_VIEW_DOWNLOADS` - the signal the system files app listens for.
 *
 * **v2.2.1 (요구사항 3)**: 예전에는 3번을 맨 먼저 보냈습니다. 그런데 크롬도 이 신호를 받아
 * 자기 다운로드 화면(chrome://downloads)을 열어, 사용자가 '다운로드 목록 열기'를 누르면
 * 지니브라우저가 아니라 크롬이 떴습니다. 이제는
 *   - 파일 탐색기(DocumentsUI·내 파일)를 가장 먼저 보내고,
 *   - 브라우저 앱은 후보에서 아예 빼며(다른 앱이 하나도 없을 때만 마지막 수단),
 *   - 인텐트는 그 앱에만(setPackage) 보내 엉뚱한 앱이 받지 않게 합니다.
 * 두 번째 길(`file://` 폴더)은 Android 7부터 FileUriExposedException 이라 대개 곧바로 실패하고,
 * 그때는 다음 후보로 넘어갑니다.
 */
object DownloadsFolder {

    /**
     * `DownloadManager.ACTION_VIEW_DOWNLOADS`(과 폴더 mime)를 가로채 자기 다운로드 화면을 여는
     * 브라우저들. 파일 탐색기가 아니므로 이 앱들에는 보내지 않습니다.
     */
    private val BROWSER_PACKAGES = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "com.sec.android.app.sbrowser",
        "com.sec.android.app.sbrowser.beta",
        "com.naver.whale",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.opera.gx",
        "org.mozilla.firefox",
        "org.mozilla.firefox_beta",
        "com.microsoft.emmx",
        "com.brave.browser",
        "com.kiwibrowser.browser",
        "com.duckduckgo.mobile.android",
        "com.yandex.browser",
        "com.vivaldi.browser",
        "jp.co.fenrir.yahoo.browser",
        "com.ecosia.android"
    )

    /** 파일 탐색기로 보이는 패키지 이름 조각들. 있으면 이 앱을 가장 먼저 고릅니다. */
    private val FILE_APP_HINTS = listOf("documentsui", "myfiles", "file", "files", "explorer")

    fun open(activity: Activity): Boolean {
        val candidates = candidateIntents()
        // (인텐트 순서, 앱 순위) 로 점수를 매겨 가장 좋은 후보부터 시도합니다.
        val attempts = ArrayList<Triple<Int, Intent, String?>>()
        candidates.forEachIndexed { index, intent ->
            val targets = targets(activity, intent)
            if (targets.isEmpty()) {
                // 패키지 가시성 때문에 목록이 비어 있을 수 있습니다. 앱을 지정하지 않고 한 번 보냅니다.
                attempts.add(Triple(index * 10 + 4, intent, null))
            } else {
                for (target in targets) {
                    val pkg = target.activityInfo?.packageName
                    attempts.add(Triple(index * 10 + rank(activity, pkg), intent, pkg))
                }
            }
        }
        attempts.sortBy { it.first }
        for (attempt in attempts) {
            if (launch(activity, attempt.second, attempt.third)) return true
        }
        Toast.makeText(
            activity,
            "다운로드 폴더를 여는 앱을 찾지 못했어요. 기본 '내 파일' 앱에서 Download 폴더를 열어 주세요.",
            Toast.LENGTH_LONG
        ).show()
        return false
    }

    /**
     * 폴더를 여는 길들을 시도 순서대로 돌려줍니다 (v2.2.1).
     *  - `documentIntent()`: DocumentsUI·내 파일 (파일 탐색기)
     *  - `folderIntent()`: 폴더 mime 만 아는 파일 앱
     *  - `downloadManagerIntent()`: 예전 방식. 브라우저가 가로채므로 맨 마지막.
     */
    fun candidateIntents(): List<Intent> {
        return listOf(documentIntent(), folderIntent(), downloadManagerIntent())
    }

    /**
     * 이 앱에 얼마나 먼저 보낼지. 낮을수록 먼저입니다.
     *  0 = 파일 탐색기처럼 보이는 앱, 1 = 그 밖의 앱, 2 = 브라우저(크롬 등), 3 = 우리 앱.
     */
    fun rank(activity: Activity, packageName: String?): Int {
        val pkg = packageName?.lowercase() ?: return 1
        if (pkg.isBlank()) return 1
        if (pkg == activity.packageName.lowercase()) return 3
        if (pkg in BROWSER_PACKAGES) return 2
        if (FILE_APP_HINTS.any { pkg.contains(it) }) return 0
        return 1
    }

    /** 이 앱이 브라우저라서 폴더 열기 후보에서 빼야 하는지 (테스트용 공개 함수). */
    fun isBrowser(packageName: String?): Boolean {
        return !packageName.isNullOrBlank() && packageName.lowercase() in BROWSER_PACKAGES
    }

    private fun targets(activity: Activity, intent: Intent): List<ResolveInfo> {
        return try {
            activity.packageManager.queryIntentActivities(intent, 0)
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private fun documentIntent(): Intent {
        val uri = Uri.parse(
            "content://com.android.externalstorage.documents/document/primary%3A" +
                Environment.DIRECTORY_DOWNLOADS
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun folderIntent(): Intent {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.fromFile(dir), "resource/folder")
        }
    }

    private fun downloadManagerIntent(): Intent {
        return Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
    }

    private fun launch(activity: Activity, intent: Intent, packageName: String?): Boolean {
        return try {
            val directed = Intent(intent)
            if (!packageName.isNullOrBlank()) directed.setPackage(packageName)
            activity.startActivity(directed)
            true
        } catch (t: Throwable) {
            false
        }
    }
}

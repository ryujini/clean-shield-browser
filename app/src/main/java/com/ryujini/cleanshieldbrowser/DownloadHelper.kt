package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment

/**
 * 일반(점진식) 파일 내려받기 (v1.5.0 → v2.1.7).
 *
 * v2.1.7 (요구사항 1): 영상·음원처럼 용량이 큰 파일은 안드로이드 기본 내려받기(DownloadManager)
 * 대신 앱의 [DownloadService] 로 보내 **나눠 받기(4~8스레드)** 를 씁니다. DownloadService 가
 * 서버의 `Accept-Ranges` 를 보고 나눌 수 없으면 스스로 한 줄기로 내려갑니다.
 *
 * APK 는 예전처럼 DownloadManager 로 받습니다. 완료 알림을 누르면 폰의 설치 화면이 열리는
 * 안드로이드 기본 흐름을 그대로 쓰기 위해서입니다(앱은 설치 권한을 갖지 않습니다).
 */
object DownloadHelper {

    fun mimeFor(url: String): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            path.endsWith(".mp4") || path.endsWith(".m4v") -> "video/mp4"
            path.endsWith(".webm") -> "video/webm"
            path.endsWith(".mkv") -> "video/x-matroska"
            path.endsWith(".mp3") -> "audio/mpeg"
            path.endsWith(".m4a") -> "audio/mp4"
            path.endsWith(".m3u8") -> "application/vnd.apple.mpegurl"
            else -> "video/*"
        }
    }

    private fun extensionFor(url: String): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        val ext = path.substringAfterLast('.', "")
        return if (ext.length in 2..5) "." + ext else ".mp4"
    }

    fun fileNameFor(url: String): String {
        var name = try {
            Uri.parse(url).lastPathSegment ?: ""
        } catch (t: Throwable) {
            ""
        }
        name = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (name.length > 70) name = name.take(60)
        if (name.isBlank() || !name.contains('.')) {
            name = "video_" + System.currentTimeMillis() + extensionFor(url)
        }
        return name
    }

    /** 앱(설치 파일)은 안드로이드 기본 내려받기로 받습니다: 완료 알림 → 설치 화면. */
    private fun isInstallPackage(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".apk") || path.endsWith(".apks") || path.endsWith(".xapk")
    }

    /**
     * 파일 하나를 내려받기 시작합니다 (v2.1.7 → v2.1.8).
     * 영상·음원·그 밖의 자료는 나눠 받기 엔진(DownloadService)으로, APK 는 기본 내려받기로 갑니다.
     */
    fun startDirect(activity: Activity, url: String, referer: String, userAgent: String, cookie: String?): Boolean {
        if (url.isBlank()) return false
        if (!isInstallPackage(url)) {
            return try {
                DownloadService.startDirect(activity, url, referer, userAgent, cookie, fileNameFor(url))
                true
            } catch (t: Throwable) {
                // 전경 서비스를 못 올리는 상황(권한·메모리)에서는 기본 내려받기로 내려갑니다.
                // v2.1.8 (요구사항 2): 그때도 공용 Download 폴더가 아니라 앱 전용 영역에 넣습니다.
                startWithDownloadManager(activity, url, referer, userAgent, cookie, privateFile = true)
            }
        }
        return startWithDownloadManager(activity, url, referer, userAgent, cookie, privateFile = false)
    }

    /**
     * 안드로이드 기본 내려받기 (APK · 비상용).
     * [privateFile] 이 true 면 공용 Download 폴더 대신 앱 전용 외부 저장소
     * (`Android/data/…/files`)에 받아 갤러리·내 파일에 보이지 않게 합니다(v2.1.8).
     */
    fun startWithDownloadManager(
        activity: Activity,
        url: String,
        referer: String,
        userAgent: String,
        cookie: String?,
        privateFile: Boolean = false
    ): Boolean {
        return try {
            val manager = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val name = fileNameFor(url)
            val request = DownloadManager.Request(Uri.parse(url))
            request.setTitle(name)
            request.setDescription("지니브라우저에서 내려받는 중")
            request.setMimeType(mimeFor(url))
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            if (privateFile) {
                request.setDestinationInExternalFilesDir(activity, null, name)
            } else {
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            }
            if (referer.isNotBlank()) request.addRequestHeader("Referer", referer)
            if (userAgent.isNotBlank()) request.addRequestHeader("User-Agent", userAgent)
            if (!cookie.isNullOrBlank()) request.addRequestHeader("Cookie", cookie)
            manager.enqueue(request)
            true
        } catch (t: Throwable) {
            false
        }
    }
}

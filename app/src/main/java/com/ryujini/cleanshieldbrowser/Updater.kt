package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.widget.TextView
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 새 버전 확인 · 내려받기 (v1.7.0 → v1.9.0).
 *
 * 릴리스 정보는 https://api.github.com/repos/ryujini/clean-shield-browser/releases/latest
 * 에서 읽습니다(공개 저장소, 토큰 불필요).
 *
 * v1.9.0 에서 달라진 점
 *  - `<uses-permission REQUEST_INSTALL_PACKAGES>` 를 없앴습니다. 이 권한이 Play Protect 의
 *    "유해한 앱" 경고를 띄우던 원인이라, 앱이 직접 APK 를 설치하지 않습니다.
 *  - 새 버전이 있으면 안드로이드 기본 내려받기(DownloadManager)로 다운로드 폴더에 APK 를 받고,
 *    완료 알림을 눌러 폰의 기본 설치 화면에서 설치합니다. 내려받기를 시작하지 못하면
 *    릴리스 페이지를 지금 탭 브라우저로 엽니다.
 */
object Updater {

    private const val API = "https://api.github.com/repos/ryujini/clean-shield-browser/releases/latest"

    data class Info(
        val tag: String,
        val version: String,
        val pageUrl: String,
        val apkUrl: String?,
        val notes: String
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /** "v1.7.0" 같은 이름을 숫자 목록으로 바꿉니다. */
    fun versionParts(text: String): List<Int> {
        val cleaned = text.trim().removePrefix("v").removePrefix("V")
        val out = ArrayList<Int>()
        for (part in cleaned.split('.')) {
            out.add(part.filter { it.isDigit() }.toIntOrNull() ?: 0)
        }
        while (out.size < 3) out.add(0)
        return out
    }

    /** remote 가 local 보다 새 버전인지. */
    fun isNewer(remote: String, local: String): Boolean {
        val a = versionParts(remote)
        val b = versionParts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrNull(i) ?: 0
            val y = b.getOrNull(i) ?: 0
            if (x != y) return x > y
        }
        return false
    }

    /** 최신 릴리스를 읽어 옵니다. 실패하면 null 과 이유를 돌려줍니다. */
    fun fetchLatest(onDone: (Info?, String?) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        Thread {
            var info: Info? = null
            var error: String? = null
            try {
                val request = Request.Builder()
                    .url(API)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "JiniBrowser")
                    .build()
                client.newCall(request).execute().use { response ->
                    val raw = response.body?.string() ?: ""
                    if (!response.isSuccessful) {
                        error = "GitHub 에서 답을 받지 못했어요 (오류 " + response.code + ")"
                    } else {
                        info = parse(raw)
                        if (info == null) error = "릴리스 내용을 읽지 못했어요"
                    }
                }
            } catch (t: Throwable) {
                error = "인터넷 연결을 확인해 주세요. (" + t.javaClass.simpleName + ")"
            }
            handler.post { onDone(info, error) }
        }.start()
    }

    private fun parse(raw: String): Info? {
        return try {
            val json = JSONObject(raw)
            val tag = json.optString("tag_name")
            if (tag.isBlank()) return null
            val page = json.optString("html_url")
            val notes = json.optString("body")
            var apk: String? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                // jini-browser-vX.Y.Z.apk 를 우선 고르고, 없으면 첫 .apk 자산을 씁니다.
                for (i in 0 until assets.length()) {
                    val item = assets.optJSONObject(i) ?: continue
                    val name = item.optString("name")
                    if (!name.endsWith(".apk", true)) continue
                    val url = item.optString("browser_download_url")
                    if (apk == null) apk = url
                    if (name.startsWith("jini-browser")) {
                        apk = url
                        break
                    }
                }
            }
            Info(tag = tag, version = tag.removePrefix("v").removePrefix("V"), pageUrl = page, apkUrl = apk, notes = notes)
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * 새 버전 APK 를 폰의 다운로드 폴더로 받습니다 (v1.9.0).
     *
     * 앱 안에서 설치 화면을 열지 않으므로 설치 관련 권한이 필요 없습니다. 내려받기 알림을 누르면
     * 폰의 기본 설치기가 열립니다. 내려받기를 시작하지 못하면 릴리스 페이지를 브라우저로 엽니다.
     * [progress] 는 진행 상황을 보여 줄 글자 뷰이고, [openPage] 는 지금 탭에서 주소를 여는 함수입니다.
     */
    fun downloadUpdate(activity: Activity, info: Info, progress: TextView?, openPage: (String) -> Unit) {
        val url = info.apkUrl
        if (url.isNullOrBlank()) {
            progress?.text = "새 버전 내려받기 주소를 찾지 못해 릴리스 페이지를 엽니다."
            openPage(info.pageUrl)
            return
        }
        val name = "jini-browser-v" + info.version + ".apk"
        val started = try {
            val manager = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(name)
                .setDescription("지니브라우저 새 버전(v" + info.version + ") 내려받는 중")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                .addRequestHeader("User-Agent", "JiniBrowser")
            manager.enqueue(request)
            true
        } catch (t: Throwable) {
            false
        }
        if (started) {
            progress?.text = "v" + info.version + " 내려받는 중이에요. 끝나면 알림을 눌러 설치해 주세요."
        } else {
            // 기본 내려받기를 못 쓰면 릴리스 페이지를 열어 직접 받게 합니다.
            progress?.text = "내려받기를 시작하지 못해 릴리스 페이지를 엽니다."
            openPage(url)
        }
    }
}

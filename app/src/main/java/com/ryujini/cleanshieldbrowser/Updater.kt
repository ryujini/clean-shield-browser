package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.TextView
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 새 버전 확인 · 내려받기 · 설치 (v1.7.0).
 *
 * v1.6.0 부터 APK 는 GitHub Actions 가 매번 새 debug 키로 서명해 만들어서, 새 버전을
 * 덮어 설치할 수 없었습니다. v1.7.0 부터는 고정된 서명 키로 빌드하므로, 이 버튼으로 받은
 * APK 를 그대로 덮어 설치할 수 있습니다.
 *
 * 릴리스 정보는 https://api.github.com/repos/ryujini/clean-shield-browser/releases/latest
 * 에서 읽습니다(공개 저장소, 토큰 불필요). APK 는 앱 캐시에 받아 두고 설치 화면을 띄웁니다.
 * 기기에서 "출처를 알 수 없는 앱" 허용이 꺼져 있으면 설정 화면을 열어 드립니다.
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
     * APK 를 받아 설치 화면을 띄웁니다. [progress] 는 진행 상황을 보여 줄 글자 뷰입니다.
     * 설치 허용이 꺼져 있으면 설정 화면을 열고, 사용자가 다시 누르면 이어서 설치합니다.
     */
    fun downloadAndInstall(activity: Activity, info: Info, progress: TextView?, openPage: (String) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        val url = info.apkUrl
        if (url.isNullOrBlank()) {
            openPage(info.pageUrl)
            return
        }
        if (!canInstall(activity)) {
            askInstallPermission(activity, progress)
            return
        }
        progress?.text = "새 버전(v" + info.version + ")을 내려받는 중이에요…"
        Thread {
            var file: File? = null
            var error: String? = null
            try {
                val request = Request.Builder().url(url).header("User-Agent", "JiniBrowser").build()
                client.newCall(request).execute().use { response ->
                    val body = response.body
                    if (!response.isSuccessful || body == null) {
                        error = "APK 를 받지 못했어요 (오류 " + response.code + ")"
                    } else {
                        val dir = File(activity.cacheDir, "update").apply { mkdirs() }
                        // 이전에 받다 만 파일이 있으면 지우고 새로 씁니다.
                        for (old in dir.listFiles() ?: emptyArray()) {
                            try {
                                old.delete()
                            } catch (t: Throwable) {
                            }
                        }
                        val target = File(dir, "jini-browser-v" + info.version + ".apk")
                        body.byteStream().use { input ->
                            target.outputStream().use { output ->
                                input.copyTo(output, 64 * 1024)
                            }
                        }
                        file = target
                    }
                }
            } catch (t: Throwable) {
                error = "내려받기 실패: " + (t.message ?: t.javaClass.simpleName)
            }
            handler.post {
                val apk = file
                if (apk == null) {
                    progress?.text = error ?: "APK 를 받지 못했어요"
                    openPage(info.pageUrl)
                } else {
                    progress?.text = "설치 화면을 여는 중이에요…"
                    install(activity, apk, info, progress, openPage)
                }
            }
        }.start()
    }

    private fun canInstall(activity: Activity): Boolean {
        if (Build.VERSION.SDK_INT < 26) return true
        return try {
            activity.packageManager.canRequestPackageInstalls()
        } catch (t: Throwable) {
            true
        }
    }

    private fun askInstallPermission(activity: Activity, progress: TextView?) {
        progress?.text = "설정에서 '지니브라우저'의 앱 설치 허용을 켜고, 다시 눌러 주세요."
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + activity.packageName)
            )
            activity.startActivity(intent)
        } catch (t: Throwable) {
            try {
                activity.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
            } catch (t2: Throwable) {
            }
        }
    }

    private fun install(activity: Activity, apk: File, info: Info, progress: TextView?, openPage: (String) -> Unit) {
        try {
            val uri = FileProvider.getUriForFile(activity, activity.packageName + ".files", apk)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
            progress?.text = "설치 화면에서 '설치'를 눌러 주세요."
        } catch (t: Throwable) {
            // 설치 화면을 못 열면 릴리스 페이지를 브라우저로 열어 줍니다.
            progress?.text = "설치 화면을 열지 못해 릴리스 페이지를 엽니다."
            openPage(info.pageUrl)
        }
    }
}

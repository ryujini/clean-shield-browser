package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 새 버전 확인 · 미리 내려받기 · 설치 (v1.7.0 → v2.2.4).
 *
 * 릴리스 정보는 https://api.github.com/repos/ryujini/clean-shield-browser/releases/latest
 * 에서 읽습니다(공개 저장소, 토큰 불필요).
 *
 * v2.2.4 에서 달라진 점 (요구사항 1)
 *  - 안드로이드 기본 내려받기(`DownloadManager`)를 **완전히 걷어냈습니다**. 그 방식은 내려받기
 *    알림을 누르면 폰의 기본 내려받기 목록을 거쳐야 했고, 다 받은 파일이 공개 Download 폴더에
 *    남았습니다.
 *  - 이제 앱이 직접 [UpdateDownloadService] 로 `cacheDir/updates/` 에 받아 두고, 다 받으면
 *    **앱 안 알림창**("새 버전(vX.Y.Z)이 준비됐어요")을 띄워 [업데이트] 한 번으로 안드로이드
 *    패키지 설치 화면을 엽니다. 알림바의 완료 알림도 바로 설치 화면으로 이어집니다.
 *  - 앱을 켜면 조용히 최신 릴리스를 확인해, 새 버전이 있으면 사용자가 누르지 않아도 백그라운드로
 *    미리 받아 둡니다(전경 서비스라 화면이 꺼지거나 다른 앱으로 넘어가도 이어집니다).
 *  - 설치 화면을 열려면 `REQUEST_INSTALL_PACKAGES` 권한과, 안드로이드 8.0+ 에서는 사용자가
 *    "이 출처의 앱 설치 허용"을 한 번 켜 두어야 합니다([canInstall] · [unknownSourcesIntent]).
 */
object Updater {

    private const val API = "https://api.github.com/repos/ryujini/clean-shield-browser/releases/latest"

    /** 내려받은 APK 를 두는 앱 전용 폴더 (`cacheDir/updates`). */
    const val UPDATE_DIR = "updates"

    /** 알림창에서 "나중에"를 누른 버전 — 그 버전은 다시 묻지 않습니다. */
    const val PREF_SKIP_VERSION = "update_skip_version"

    /** 마지막으로 최신 버전을 확인한 시각 (앱을 켤 때마다 GitHub 를 두드리지 않게). */
    const val PREF_CHECKED_AT = "update_checked_at"

    /** 앱을 켤 때 자동 확인은 이 간격보다 자주 하지 않습니다. */
    const val AUTO_CHECK_INTERVAL_MS = 30 * 60 * 1000L

    const val APK_MIME = "application/vnd.android.package-archive"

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

    /**
     * [UpdateDownloadService] 가 다 받았을 때 앱(MainActivity)에 알려 주는 통로.
     * 앱이 화면에 없으면 null 이고, 그때는 알림바의 완료 알림만 남습니다.
     */
    @Volatile
    var listener: ((Info) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())

    /** 지금 내려받고 있는 버전 (진행 중복 시작을 막는 데 씁니다). */
    @Volatile
    var downloadingVersion: String = ""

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

    // ------------------------------------------------------------ 내려받은 파일

    /** `jini-browser-vX.Y.Z.apk` (파일 이름은 버전마다 하나). */
    fun apkFileName(version: String): String = "jini-browser-v" + version.trim().removePrefix("v") + ".apk"

    fun updateDir(context: Context): File = File(context.cacheDir, UPDATE_DIR)

    fun apkFile(context: Context, version: String): File = File(updateDir(context), apkFileName(version))

    /** 다 받아 둔 APK 가 있으면 그 파일, 없으면 null. (0바이트 파일은 실패로 봅니다.) */
    fun readyApk(context: Context, version: String): File? {
        if (version.isBlank()) return null
        val file = apkFile(context, version)
        return if (file.isFile && file.length() > 0L) file else null
    }

    /** 앱이 스스로 내려받는 중인 버전인지. */
    fun isDownloading(version: String): Boolean =
        version.isNotBlank() && downloadingVersion == version

    /** 다 받은 APK 를 설치 화면에 넘길 content:// 주소. 실패하면 null. */
    fun apkUri(context: Context, file: File): Uri? {
        return try {
            FileProvider.getUriForFile(context, context.packageName + ".files", file)
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * 안드로이드 패키지 설치 화면을 여는 인텐트.
     *
     * `FLAG_GRANT_READ_URI_PERMISSION` 을 함께 실어, 설치 화면(다른 앱)이 우리 cacheDir 의
     * APK 를 읽을 수 있게 합니다. '내 파일'을 거치지 않고 바로 설치 화면이 열립니다.
     */
    fun installIntent(context: Context, file: File): Intent? {
        val uri = apkUri(context, file) ?: return null
        return installIntentFor(uri)
    }

    /**
     * content:// 주소로 설치 화면 인텐트를 만듭니다.
     * `FLAG_GRANT_READ_URI_PERMISSION` 을 함께 실어, 설치 화면(다른 앱)이 우리 cacheDir 의
     * APK 를 읽을 수 있게 합니다. '내 파일'을 거치지 않고 바로 설치 화면이 열립니다.
     */
    fun installIntentFor(uri: Uri): Intent? {
        return try {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } catch (t: Throwable) {
            null
        }
    }

    /** 이 앱이 지금 APK 를 설치 화면에 넘길 수 있는지 (Android 8.0+ 는 출처 허용이 필요). */
    fun canInstall(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return try {
            context.packageManager.canRequestPackageInstalls()
        } catch (t: Throwable) {
            false
        }
    }

    /** "이 출처의 앱 설치 허용"을 켜는 설정 화면. */
    fun unknownSourcesIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                .setData(Uri.parse("package:" + context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    // ------------------------------------------------------------ "나중에" 기억

    fun skippedVersion(context: Context): String =
        try {
            context.getSharedPreferences("clean_shield", Context.MODE_PRIVATE)
                .getString(PREF_SKIP_VERSION, "") ?: ""
        } catch (t: Throwable) {
            ""
        }

    /** [version] 은 다시 묻지 않습니다. 더 새 버전이 나오면 그때는 다시 묻습니다. */
    fun skipVersion(context: Context, version: String) {
        try {
            context.getSharedPreferences("clean_shield", Context.MODE_PRIVATE).edit()
                .putString(PREF_SKIP_VERSION, version)
                .apply()
        } catch (t: Throwable) {
        }
    }

    private fun lastCheckedAt(context: Context): Long =
        try {
            context.getSharedPreferences("clean_shield", Context.MODE_PRIVATE)
                .getLong(PREF_CHECKED_AT, 0L)
        } catch (t: Throwable) {
            0L
        }

    private fun markCheckedNow(context: Context) {
        try {
            context.getSharedPreferences("clean_shield", Context.MODE_PRIVATE).edit()
                .putLong(PREF_CHECKED_AT, System.currentTimeMillis())
                .apply()
        } catch (t: Throwable) {
        }
    }

    // ------------------------------------------------------------ 내려받기 시작

    /**
     * APK 를 백그라운드로 미리 받아 둡니다 (전경 서비스).
     * 이미 받아 둔 파일이 있으면 받지 않고 바로 앱에 알려 줍니다.
     */
    fun startDownload(context: Context, info: Info): Boolean {
        val url = info.apkUrl
        if (url.isNullOrBlank()) return false
        if (readyApk(context, info.version) != null) {
            notifyReady(context, info)
            return true
        }
        if (isDownloading(info.version)) return true
        return UpdateDownloadService.start(context, url, info.version)
    }

    /** 서비스가 다 받았을 때 부르는 곳. 앱이 떠 있으면 알림창을 띄우게 넘깁니다. */
    fun notifyReady(context: Context, info: Info) {
        val callback = listener ?: return
        main.post {
            try {
                callback(info)
            } catch (t: Throwable) {
            }
        }
    }

    /**
     * 앱을 켤 때 조용히 최신 버전을 확인하고, 새 버전이 있으면 사용자 조작 없이 미리 받아 둡니다.
     *
     *  - "나중에"를 누른 버전은 다시 받지 않습니다.
     *  - 이미 받아 둔 새 버전이 있으면 GitHub 를 보지 않고 바로 알려 줍니다.
     *  - 30분 안에 확인한 적이 있으면 다시 확인하지 않습니다(앱을 자주 켜도 GitHub 를 두드리지 않게).
     */
    fun autoCheck(context: Context, currentVersion: String = BuildConfig.VERSION_NAME) {
        // v2.3.0 (공통 요구사항 2): 외부 인터넷 연결이 꺼져 있으면 새 버전을 확인하지 않습니다.
        // (미리 받아 둔 APK 가 있으면 그것만 알려 줍니다 — 그것도 인터넷이 켜졌을 때만입니다.)
        if (!NetGate.allowed(context)) return
        // 1) 이미 받아 둔, 지금보다 새 버전이 있으면 바로 알림창.
        val cached = cachedNewerVersion(context, currentVersion)
        if (cached != null) {
            notifyReady(context, cached)
            return
        }
        if (System.currentTimeMillis() - lastCheckedAt(context) < AUTO_CHECK_INTERVAL_MS) return
        fetchLatest { info, _ ->
            if (info == null) return@fetchLatest
            if (!NetGate.allowed(context)) return@fetchLatest
            markCheckedNow(context)
            if (!isNewer(info.version, currentVersion)) return@fetchLatest
            if (skippedVersion(context) == info.version) return@fetchLatest
            if (info.apkUrl.isNullOrBlank()) return@fetchLatest
            startDownload(context, info)
        }
    }

    /** `cacheDir/updates` 안에서 지금 버전보다 새 APK 를 찾습니다. */
    fun cachedNewerVersion(context: Context, currentVersion: String): Info? {
        val dir = updateDir(context)
        val names = try {
            dir.list()
        } catch (t: Throwable) {
            null
        } ?: return null
        var bestVersion: String? = null
        for (name in names) {
            if (!name.startsWith("jini-browser-v") || !name.endsWith(".apk")) continue
            val version = name.removePrefix("jini-browser-v").removeSuffix(".apk")
            if (!isNewer(version, currentVersion)) continue
            if (readyApk(context, version) == null) continue
            val best = bestVersion
            if (best == null || isNewer(version, best)) bestVersion = version
        }
        val found = bestVersion ?: return null
        return Info("v" + found, found, "", null, "")
    }

    /** 다 받은 옛 APK 를 지웁니다(지금 버전과 같거나 오래된 파일만). */
    fun cleanStaleFiles(context: Context, currentVersion: String) {
        val dir = updateDir(context)
        val files = try {
            dir.listFiles()
        } catch (t: Throwable) {
            null
        } ?: return
        for (file in files) {
            val name = file.name
            if (!name.startsWith("jini-browser-v") || !name.endsWith(".apk")) continue
            val version = name.removePrefix("jini-browser-v").removeSuffix(".apk")
            if (isNewer(version, currentVersion)) continue
            try {
                file.delete()
            } catch (t: Throwable) {
            }
        }
    }
}

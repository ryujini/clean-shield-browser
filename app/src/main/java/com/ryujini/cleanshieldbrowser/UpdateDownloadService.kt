package com.ryujini.cleanshieldbrowser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * 새 버전 APK 를 앱 몫(cacheDir/updates)으로 조용히 미리 받아 두는 전경 서비스 (v2.2.4, 요구사항 1).
 *
 * 예전에는 안드로이드 기본 내려받기(`DownloadManager`)로 공개 Download 폴더에 받고, 알림을
 * 누르면 폰의 기본 내려받기 목록을 거쳐 설치 화면으로 갔습니다. 이제는
 *  - 앱이 직접 받아 앱 전용 폴더에 두고,
 *  - 다 받으면 앱 안 알림창("새 버전이 준비됐어요")과 알림바 완료 알림을 함께 띄웁니다.
 *
 * 전경 서비스(`dataSync`)라 화면을 꺼 두거나 다른 앱으로 넘어가도 받는 일이 멈추지 않습니다.
 * 알림을 허용하지 않은 폰에서도 받는 일은 그대로 이어집니다.
 */
class UpdateDownloadService : Service() {

    private var thread: Thread? = null
    private var lastShownPercent = -1
    private var lastShownAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val url = intent?.getStringExtra(EXTRA_URL)
        val version = intent?.getStringExtra(EXTRA_VERSION)
        if (url.isNullOrBlank() || version.isNullOrBlank()) {
            stopSelfSafely(startId)
            return START_NOT_STICKY
        }
        Updater.downloadingVersion = version
        startForegroundCompat(buildProgress(version, null))
        thread = Thread {
            val ok = runCatching { download(url, version) }.getOrDefault(false)
            Updater.downloadingVersion = ""
            if (ok) {
                val info = Updater.Info("v" + version, version, "", url, "")
                // 앱이 떠 있으면 인앱 알림창, 아니면 알림바의 완료 알림으로 이어집니다.
                notify(completed(version))
                Updater.notifyReady(this, info)
            } else {
                notify(failed(version))
            }
            stopSelfSafely(startId)
        }.apply {
            name = "jini-update-download"
            isDaemon = true
            start()
        }
        return START_NOT_STICKY
    }

    /** 받는 일. 성공하면 완성된 파일만 남기고, 실패하면 임시 파일을 지웁니다. */
    private fun download(url: String, version: String): Boolean {
        val dir = Updater.updateDir(this)
        if (!dir.isDirectory && !dir.mkdirs()) return false
        val target = Updater.apkFile(this, version)
        if (target.isFile && target.length() > 0L) return true
        val temp = File(dir, Updater.apkFileName(version) + ".part")
        val client = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "JiniBrowser")
            .header("Accept", "application/vnd.android.package-archive")
            .build()
        var written = 0L
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return false
                val body = response.body ?: return false
                val total = body.contentLength()
                body.byteStream().use { input ->
                    FileOutputStream(temp).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (Thread.currentThread().isInterrupted) return false
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            written += read
                            val percent = if (total > 0) ((written * 100) / total).toInt() else -1
                            if (percent >= 0) showProgress(version, percent)
                        }
                        output.flush()
                    }
                }
            }
            if (written <= 0L) {
                temp.delete()
                return false
            }
            if (target.exists()) target.delete()
            val moved = temp.renameTo(target)
            if (!moved) {
                // 이름 바꾸기가 안 되는 저장소면 그대로 복사합니다.
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            target.isFile && target.length() > 0L
        } catch (t: Throwable) {
            try {
                temp.delete()
            } catch (e: Throwable) {
            }
            false
        }
    }

    private fun showProgress(version: String, percent: Int) {
        val now = System.currentTimeMillis()
        if (percent == lastShownPercent) return
        if (percent < 100 && now - lastShownAt < 400L) return
        lastShownPercent = percent
        lastShownAt = now
        notify(buildProgress(version, percent))
    }

    private fun buildProgress(version: String, percent: Int?): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("지니브라우저 · 새 버전 v" + version)
            .setContentText(
                if (percent == null) "새 버전을 미리 받아 두는 중이에요"
                else "새 버전을 미리 받아 두는 중이에요 (" + percent + "%)"
            )
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openApp())
        if (percent == null) {
            builder.setProgress(0, 0, true)
        } else {
            builder.setProgress(100, percent.coerceIn(0, 100), false)
        }
        return builder.build()
    }

    /**
     * 완료 알림. 누르면 **바로 안드로이드 패키지 설치 화면**이 열립니다
     * (`FLAG_GRANT_READ_URI_PERMISSION` 으로 설치 화면이 APK 를 읽습니다).
     * 아직 "이 출처의 앱 설치 허용"을 켜지 않았으면 앱을 열어 안내 창을 띄웁니다.
     */
    private fun completed(version: String): Notification {
        val file = Updater.readyApk(this, version)
        val install = if (file != null && Updater.canInstall(this)) Updater.installIntent(this, file) else null
        val intent = install ?: Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_UPDATE_READY, version)
        }
        if (install != null) {
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pending = PendingIntent.getActivity(
            this,
            2,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("새 버전 v" + version + "이 준비됐어요")
            .setContentText("눌러서 바로 업데이트하세요")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "새 버전 v" + version + "을 미리 받아 두었어요. 누르면 바로 설치 화면이 열립니다. " +
                        "설정·즐겨찾기는 그대로 남습니다."
                )
            )
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun failed(version: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("새 버전 v" + version + "을 받지 못했어요")
            .setContentText("인터넷 연결을 확인한 뒤 🛡 설정에서 다시 확인해 주세요")
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun openApp(): PendingIntent {
        return PendingIntent.getActivity(
            this,
            3,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun startForegroundCompat(notification: Notification) {
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                } else {
                    0
                }
            )
        } catch (t: Throwable) {
            // 전경 서비스를 시작하지 못하는 상황에서도 앱이 죽지 않게 합니다.
        }
    }

    private fun notify(notification: Notification) {
        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, notification)
        } catch (t: Throwable) {
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "앱 업데이트",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "새 버전을 미리 받아 두고, 다 받으면 알려 줍니다."
                    setShowBadge(false)
                }
            )
        } catch (t: Throwable) {
        }
    }

    private fun stopSelfSafely(startId: Int) {
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (t: Throwable) {
        }
        stopSelf(startId)
    }

    override fun onDestroy() {
        try {
            thread?.interrupt()
        } catch (t: Throwable) {
        }
        thread = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_VERSION = "version"

        private const val CHANNEL_ID = "jini_app_update"
        private const val NOTIFICATION_ID = 7824

        /**
         * 새 버전 APK 를 받기 시작합니다.
         * 같은 버전을 이미 받는 중이면 다시 시작하지 않고 true 를 돌려줍니다.
         */
        fun start(context: Context, url: String, version: String): Boolean {
            // v2.3.0 (공통 요구사항 1): 외부 인터넷 연결이 꺼져 있으면 받지 않습니다.
            if (!NetGate.allowed(context)) return false
            if (Updater.isDownloading(version)) return true
            return try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, UpdateDownloadService::class.java).apply {
                        putExtra(EXTRA_URL, url)
                        putExtra(EXTRA_VERSION, version)
                    }
                )
                true
            } catch (t: Throwable) {
                false
            }
        }

        /** v2.3.0 (공통 요구사항 1): 인터넷을 끌 때 미리 받던 APK 도 멈춥니다. */
        fun cancel(context: Context) {
            try {
                context.stopService(Intent(context, UpdateDownloadService::class.java))
            } catch (t: Throwable) {
            }
        }
    }
}

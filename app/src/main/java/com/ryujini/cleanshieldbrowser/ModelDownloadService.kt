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

/**
 * 온디바이스 모델(Qwen2.5-1.5B, 약 1.6GB)을 화면이 꺼지거나 다른 앱으로 넘어가도 끝까지 받는
 * 전경 서비스 (v2.2.3, 요구사항 3).
 *
 * `projects/jini-memo` 의 `ModelDownloadService` 와 같은 방식입니다.
 *  - 받는 동안 알림바에 `내려받는 중 42% (240MB / 1.6GB)` 와 진행 막대를 보여 줍니다.
 *  - 다 받거나 실패하면 알림을 지우고 스스로 멈춥니다.
 *  - 진행 상황은 [ModelDownloadBus] 로 🛡 설정 화면과 나눠 봅니다.
 *
 * 안드로이드는 `foregroundServiceType="dataSync"` 전경 서비스에서만 이렇게 오래 받게 해 주므로,
 * 매니페스트에 서비스와 `FOREGROUND_SERVICE_DATA_SYNC` 권한을 함께 적어 두었습니다.
 * 알림은 안드로이드 13+ 에서 `POST_NOTIFICATIONS` 를 허용해야 보이지만, 허용하지 않아도
 * 받는 일 자체는 그대로 이어집니다(서비스는 알림 없이도 동작).
 */
class ModelDownloadService : Service() {

    private var thread: Thread? = null
    private var lastShownPercent: Int = -1
    private var lastShownAt: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (ModelDownloadBus.isRunning()) {
            // 다른 내려받기가 이미 돌고 있으면 겹쳐 받지 않습니다.
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val title = when (action) {
            ACTION_DOWNLOAD -> "온디바이스 모델"
            ACTION_SHARED_IMPORT -> "다른 지니 앱의 모델"
            else -> "모델"
        }
        ModelDownloadBus.start(title + " 준비 중…")
        startForegroundCompat(buildNotification(title + " 준비 중…", indeterminate = true))

        thread = Thread {
            val outcome = runCatching { work(action, intent) }
            val error = outcome.exceptionOrNull()?.message
            val success = error == null
            val message = when {
                !success -> error ?: (title + "을 준비하지 못했습니다.")
                action == ACTION_SHARED_IMPORT -> "다른 지니 앱의 모델을 가져왔습니다. 이제 폰 안에서 씁니다."
                else -> "온디바이스 모델을 준비했습니다. 이제 폰 안에서 씁니다."
            }
            ModelDownloadBus.finish(message, success)
            notify(buildNotification(message, indeterminate = false, done = success))
            stopSelfSafely(startId)
        }.apply {
            name = "jini-model-download"
            isDaemon = true
            start()
        }
        return START_NOT_STICKY
    }

    /** 실제 내려받기·가져오기. 실패하면 예외를 던져 안내에 그대로 남깁니다. */
    private fun work(action: String, intent: Intent) {
        val store = ModelStore(applicationContext)
        when (action) {
            ACTION_DOWNLOAD -> {
                val url = intent.getStringExtra(EXTRA_URL)?.takeIf { it.isNotBlank() }
                    ?: JiniModel.DEFAULT_URL
                store.download(url) { done, total ->
                    publish("내려받는 중", done, total)
                }
            }
            ACTION_SHARED_IMPORT -> {
                val authority = intent.getStringExtra(EXTRA_AUTHORITY) ?: return
                val size = intent.getLongExtra(EXTRA_SIZE, 0L)
                val fileName = intent.getStringExtra(EXTRA_FILE) ?: JiniModel.FILE_NAME
                val shared = ModelState(
                    ready = true,
                    fileName = fileName,
                    sizeBytes = size,
                    source = authority
                )
                ModelShare.import(applicationContext, shared, store) { done, total ->
                    publish("가져오는 중", done, total)
                }
            }
        }
    }

    private fun publish(label: String, done: Long, total: Long) {
        ModelDownloadBus.progress(label, done, total)
        val state = ModelDownloadBus.state()
        val percent = state.percent
        val now = System.currentTimeMillis()
        val shown = percent?.let { (it * 100).toInt() } ?: -1
        // 알림은 1초에 한 번 정도만 새로 그립니다(자주 그리면 배터리를 씁니다).
        if (shown == lastShownPercent && now - lastShownAt < 1000L) return
        lastShownPercent = shown
        lastShownAt = now
        notify(buildNotification(state.text, indeterminate = percent == null))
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
            // 전경 서비스를 시작하지 못하는 상황(권한·백그라운드 제한)에서도 앱이 죽지 않게 합니다.
        }
    }

    private fun notify(notification: Notification) {
        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, notification)
        } catch (t: Throwable) {
        }
    }

    private fun buildNotification(
        label: String,
        indeterminate: Boolean,
        done: Boolean = false
    ): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(
                if (done) android.R.drawable.stat_sys_download_done
                else android.R.drawable.stat_sys_download
            )
            .setContentTitle("지니브라우저 · " + JiniModel.LABEL)
            .setContentText(label)
            .setStyle(NotificationCompat.BigTextStyle().bigText(label))
            .setContentIntent(open)
            .setOngoing(!done)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (done) {
            builder.setProgress(0, 0, false)
        } else if (indeterminate) {
            builder.setProgress(0, 0, true)
        } else {
            val percent = ModelDownloadBus.state().percent
            if (percent == null) {
                builder.setProgress(0, 0, true)
            } else {
                builder.setProgress(100, (percent * 100).toInt().coerceIn(0, 100), false)
            }
        }
        return builder.build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "모델 다운로드",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "온디바이스 AI 모델을 내려받는 동안 진행률을 보여 줍니다."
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
        /** 내려받기 시작. */
        const val ACTION_DOWNLOAD = "com.ryujini.cleanshieldbrowser.action.MODEL_DOWNLOAD"

        /** 다른 지니 앱이 나눠 주는 모델 가져오기. */
        const val ACTION_SHARED_IMPORT = "com.ryujini.cleanshieldbrowser.action.MODEL_SHARED_IMPORT"

        const val EXTRA_URL = "url"
        const val EXTRA_AUTHORITY = "authority"
        const val EXTRA_SIZE = "size"
        const val EXTRA_FILE = "file"

        private const val CHANNEL_ID = "jini_model_download"
        private const val NOTIFICATION_ID = 4401

        /** Qwen2.5-1.5B 를 내려받기 시작합니다(기본 주소는 [JiniModel.DEFAULT_URL]). */
        fun startDownload(context: Context, url: String = JiniModel.DEFAULT_URL) {
            start(
                context,
                Intent(context, ModelDownloadService::class.java).apply {
                    action = ACTION_DOWNLOAD
                    putExtra(EXTRA_URL, url)
                }
            )
        }

        /** 다른 지니 앱이 가진 모델을 가져오기 시작합니다. */
        fun startSharedImport(context: Context, shared: ModelState) {
            if (shared.source.isEmpty()) return
            start(
                context,
                Intent(context, ModelDownloadService::class.java).apply {
                    action = ACTION_SHARED_IMPORT
                    putExtra(EXTRA_AUTHORITY, shared.source)
                    putExtra(EXTRA_SIZE, shared.sizeBytes)
                    putExtra(EXTRA_FILE, shared.fileName)
                }
            )
        }

        private fun start(context: Context, intent: Intent) {
            if (ModelDownloadBus.isRunning()) return
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (t: Throwable) {
                // 안드로이드가 백그라운드 시작을 막아도 앱이 죽지 않게 안내만 남깁니다.
                ModelDownloadBus.finish(
                    "모델 내려받기를 시작하지 못했습니다: " + (t.message ?: t.javaClass.simpleName),
                    success = false
                )
            }
        }
    }
}

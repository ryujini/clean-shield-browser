package com.ryujini.cleanshieldbrowser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder

/**
 * 화면 녹화 서비스 (v2.1.7, 요구사항 2).
 *
 * 화면 녹화는 앱을 나가도 계속되어야 해서 전경 서비스로 돕니다. 녹화 중에는 알림에
 * **⏹ 정지** 단추가 늘 떠 있어, 어떤 화면에 있든 한 번에 끝낼 수 있습니다.
 *
 * 녹화 권한(MediaProjection)은 사용자가 영상 전체화면·재생 창의 `🔴` 를 눌렀을 때 안드로이드가
 * 띄우는 "화면 녹화를 시작할까요?" 창에서 받습니다. 이 서비스는 그 결과(코드·데이터)만 넘겨
 * 받아 실제 녹화([ScreenRecorder])를 만듭니다.
 *
 * v2.1.8 (요구사항 5): 순수 영상 뷰만 잘라 담습니다([ScreenRecorder] 의 crop).
 * 파일은 앱 비공개 보관함의 `Recording` 폴더(`filesDir/archive/Recording`)에
 * `지니녹화_날짜_시간.mp4` 로 저장됩니다 — 갤러리·내 파일에는 보이지 않습니다.
 */
class ScreenRecordService : Service() {

    companion object {
        private const val CHANNEL_ID = "clean_shield_record"
        private const val NOTIF_ID = 4401
        private const val NOTIF_FAILED = 4402
        private const val ACTION_STOP = "com.ryujini.cleanshieldbrowser.STOP_RECORDING"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_DATA = "data"
        private const val EXTRA_AUDIO = "audio"
        private const val EXTRA_CROP = "crop"

        /** 지금 녹화 중인지 (🛡 설정 줄의 글자를 바꾸는 데 씁니다). */
        @Volatile
        var isRecording: Boolean = false
            private set

        /** 마지막으로 저장한 파일 이름 (안내 문구에 씁니다). */
        @Volatile
        var lastName: String = ""
            private set

        /** 사용자가 화면 녹화 권한 창에서 "허용"을 누른 결과를 넘겨 녹화를 시작합니다. */
        fun start(ctx: Context, resultCode: Int, data: Intent, withAudio: Boolean, crop: android.graphics.Rect? = null) {
            val intent = Intent(ctx, ScreenRecordService::class.java).apply {
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_DATA, data)
                putExtra(EXTRA_AUDIO, withAudio)
                if (crop != null) putExtra(EXTRA_CROP, crop)
            }
            ctx.startForegroundService(intent)
        }

        /** 녹화를 끝냅니다. 알림의 ⏹ 정지 단추와 같은 일을 합니다. */
        fun stop(ctx: Context) {
            if (!isRecording) return
            try {
                ctx.startService(Intent(ctx, ScreenRecordService::class.java).apply { action = ACTION_STOP })
            } catch (t: Throwable) {
                try {
                    ctx.stopService(Intent(ctx, ScreenRecordService::class.java))
                } catch (t2: Throwable) {
                }
            }
        }
    }

    private var recorder: ScreenRecorder? = null
    private var projection: MediaProjection? = null
    private var stopping = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            // 사용자가 안드로이드의 "녹화 중지" 알림이나 화면 공유 표시에서 멈춘 경우.
            finishRecording()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return START_NOT_STICKY

        if (intent.action == ACTION_STOP) {
            finishRecording()
            return START_NOT_STICKY
        }

        // 전경 서비스는 5초 안에 알림을 올려야 합니다. 되는 대로 먼저 올립니다.
        try {
            startAsForeground(preparingNotification())
        } catch (t: Throwable) {
        }

        if (isRecording) return START_NOT_STICKY

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_DATA)
        }
        val withAudio = intent.getBooleanExtra(EXTRA_AUDIO, true)
        val crop: android.graphics.Rect? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_CROP, android.graphics.Rect::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_CROP)
        }
        if (data == null) {
            failed("화면 녹화 권한을 받지 못했어요")
            return START_NOT_STICKY
        }

        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val made = manager.getMediaProjection(resultCode, data)
            if (made == null) {
                failed("화면 녹화를 시작하지 못했어요")
                return START_NOT_STICKY
            }
            // Android 14 부터는 화면을 만들기 전에 콜백을 등록해야 합니다.
            try {
                made.registerCallback(projectionCallback, null)
            } catch (t: Throwable) {
            }
            projection = made
            val cast = ScreenRecorder(this, made, withAudio, crop)
            if (!cast.start()) {
                try {
                    made.stop()
                } catch (t: Throwable) {
                }
                failed("화면 녹화를 시작하지 못했어요")
                return START_NOT_STICKY
            }
            recorder = cast
            isRecording = true
            lastName = cast.fileName
            notifyRecording(cast.fileName, cast.audioCaptured)
        } catch (t: Throwable) {
            failed("화면 녹화를 시작하지 못했어요")
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try {
            if (recorder?.isRecording == true) recorder?.stop()
        } catch (t: Throwable) {
        }
        recorder = null
        isRecording = false
        super.onDestroy()
    }

    /** 녹화를 끝내고 보관함 Recording 폴더에 둔 뒤 알립니다. */
    private fun finishRecording() {
        if (stopping) return
        stopping = true
        val cast = recorder
        recorder = null
        try {
            cast?.stop()
        } catch (t: Throwable) {
        }
        // 파일 이름은 stop() 뒤에 읽습니다. 아무 장면도 담지 못했으면 [ScreenRecorder] 가
        // 이름을 비우고 깨진 파일을 지우기 때문입니다.
        val savedName = cast?.fileName?.takeIf { it.isNotBlank() } ?: lastName
        isRecording = false
        try {
            projection?.unregisterCallback(projectionCallback)
        } catch (t: Throwable) {
        }
        projection = null
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (t: Throwable) {
        }
        if (savedName.isNotBlank()) {
            notifyDone(savedName)
        }
        stopSelf()
    }

    // ---------------------------------------------------------------- 알림

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL_ID, "화면 녹화", NotificationManager.IMPORTANCE_LOW)
        channel.description = "지니브라우저의 화면 녹화 상태와 정지 단추"
        channel.setShowBadge(false)
        manager.createNotificationChannel(channel)
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun stopAction(): PendingIntent {
        val intent = Intent(this, ScreenRecordService::class.java).apply { action = ACTION_STOP }
        return PendingIntent.getService(
            this,
            1,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun preparingNotification(): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("🔴 화면 녹화 준비 중")
            .setContentText("녹화를 시작하고 있어요…")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun notifyRecording(fileName: String, withAudio: Boolean) {
        val text = (if (withAudio) "화면과 앱 소리를 담는 중" else "화면을 담는 중") +
            " · " + fileName + " · 앱 보관함"
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("🔴 화면 녹화 중")
            .setContentText(text)
            .setStyle(
                Notification.BigTextStyle().bigText(
                    text + "\n\n끝내려면 아래 ⏹ 정지 를 누르세요. 녹화한 영상은 앱 보관함의 " +
                        "Recording 폴더에 저장됩니다(다운로드 탐색기에서 볼 수 있어요)."
                )
            )
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                        this,
                        android.R.drawable.ic_media_pause
                    ),
                    "⏹ 정지",
                    stopAction()
                ).build()
            )
            .build()
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification)
        } catch (t: Throwable) {
        }
    }

    private fun notifyDone(fileName: String) {
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("녹화를 저장했어요")
            .setContentText(fileName + " · 앱 보관함 · Recording")
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setAutoCancel(true)
            .build()
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.cancel(NOTIF_ID)
            manager.notify(NOTIF_ID, notification)
        } catch (t: Throwable) {
        }
    }

    private fun failed(message: String) {
        isRecording = false
        try {
            val notification = Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("화면 녹화를 시작하지 못했어요")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setAutoCancel(true)
                .build()
            getSystemService(NotificationManager::class.java).notify(NOTIF_FAILED, notification)
        } catch (t: Throwable) {
        }
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (t: Throwable) {
        }
        stopSelf()
    }
}

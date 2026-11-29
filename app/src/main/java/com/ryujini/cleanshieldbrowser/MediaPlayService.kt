package com.ryujini.cleanshieldbrowser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import java.util.Locale

/**
 * 유튜브 백그라운드 재생을 지켜 주는 전경 서비스 (v1.4.0 → v1.6.0).
 *
 * 화면을 끄거나 다른 앱으로 넘어가면 안드로이드는 앱을 캐시 상태로 얼립니다. 그러면
 * WebView 의 오디오도 끊깁니다. 이 서비스가 전경(mediaPlayback)으로 떠 있는 동안은
 * 앱이 얼지 않고, CPU 가 잠들지 않도록 부분 WakeLock 도 잡습니다.
 *
 * v1.6.0: 취침 타이머가 걸려 있으면 알림에 "남은 시간 MM:SS" 를 5초마다 갱신해 보여 주고,
 * 시간이 다 되면 서비스를 스스로 끝냅니다.
 */
class MediaPlayService : Service() {

    companion object {
        private const val CHANNEL_ID = "clean_shield_bgplay"
        private const val NOTIF_ID = 4301
        private const val WAKE_LOCK_TAG = "CleanShield:bgplay"
        private const val PREFS = "clean_shield"
        private const val KEY_SLEEP_UNTIL = "sleep_until"

        /** 화면이 꺼져도 소리가 이어지도록 서비스를 띄웁니다. 실패해도 앱은 계속 됩니다. */
        fun start(ctx: Context) {
            try {
                ctx.startForegroundService(Intent(ctx, MediaPlayService::class.java))
            } catch (t: Throwable) {
            }
        }

        fun stop(ctx: Context) {
            try {
                ctx.stopService(Intent(ctx, MediaPlayService::class.java))
            } catch (t: Throwable) {
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var running = false

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            var keepGoing = true
            try {
                val until = prefs().getLong(KEY_SLEEP_UNTIL, 0L)
                if (until > 0L) {
                    val left = until - System.currentTimeMillis()
                    if (left <= 0L) {
                        keepGoing = false
                    } else {
                        notifyTimer(left)
                    }
                } else {
                    notifyTimer(-1L)
                }
            } catch (t: Throwable) {
            }
            if (!keepGoing) {
                running = false
                stopSelf()
                return
            }
            handler.postDelayed(this, 5000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            createChannel()
            startForeground(NOTIF_ID, notification(textFor(remainingMs())))
        } catch (t: Throwable) {
            // Android 12+ 백그라운드 시작 제한 등: 알림 없이도 재생은 계속 진행됩니다.
        }
        acquireWakeLock()
        if (!running) {
            running = true
            handler.postDelayed(ticker, 1000)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(ticker)
        releaseWakeLock()
        super.onDestroy()
    }

    private fun prefs() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun remainingMs(): Long {
        val until = prefs().getLong(KEY_SLEEP_UNTIL, 0L)
        if (until <= 0L) return -1L
        return until - System.currentTimeMillis()
    }

    private fun textFor(left: Long): String {
        if (left <= 0L) return "화면을 꺼도 소리가 이어집니다"
        val seconds = (left + 999) / 1000
        val label = String.format(Locale.KOREA, "%02d:%02d", seconds / 60, seconds % 60)
        return "⏱ 남은 시간 " + label + " · 화면을 꺼도 소리가 이어집니다"
    }

    private fun notifyTimer(left: Long) {
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NOTIF_ID, notification(textFor(left)))
        } catch (t: Throwable) {
        }
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld == true) return
            val power = getSystemService(Context.POWER_SERVICE) as PowerManager
            val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            lock.setReferenceCounted(false)
            // 한 번에 두 시간까지만 잡고, 다시 부를 때마다 갱신합니다.
            lock.acquire(2 * 60 * 60 * 1000L)
            wakeLock = lock
        } catch (t: Throwable) {
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (t: Throwable) {
        }
        wakeLock = null
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "유튜브 백그라운드 재생",
            NotificationManager.IMPORTANCE_MIN
        )
        channel.description = "화면을 꺼도 유튜브 소리가 이어지도록 유지합니다"
        channel.setShowBadge(false)
        manager.createNotificationChannel(channel)
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("유튜브 백그라운드 재생")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }
}

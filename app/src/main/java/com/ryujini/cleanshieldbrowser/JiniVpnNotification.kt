package com.ryujini.cleanshieldbrowser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.ServiceCompat
import com.tim.notification.VpnServiceNotification

/**
 * 앱 안 VPN 이 켜져 있는 동안 내려 주는 알림 (v2.3.1, 요구사항 3).
 *
 * `com.tim.openvpn` 엔진은 VPN 을 [Service.startForeground] 로 돌려야 하므로 알림이 꼭
 * 필요합니다. 엔진의 기본 알림은 영어("VPN Service")라, 같은 자리에 한국어 안내를 내려 줍니다.
 *
 * 엔진은 이 클래스를 **클래스 이름으로** 찾아 생성하므로(생성자 `(Service, NotificationManager)`),
 * 패키지·생성자 모양을 바꾸면 안 됩니다. 알림의 [Notification.Builder] 는 앱이 백그라운드에
 * 있어도 시스템이 그려 주며, 누르면 지니브라우저가 열립니다.
 */
class JiniVpnNotification(
    private val service: Service,
    private val notificationManager: NotificationManager
) : VpnServiceNotification {

    override fun withTimer(): Boolean = false

    override fun start() {
        ServiceCompat.startForeground(
            service,
            NOTIFICATION_ID,
            createNotification(""),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
    }

    override fun stop() {
        ServiceCompat.stopForeground(service, ServiceCompat.STOP_FOREGROUND_REMOVE)
        runCatching { notificationManager.cancel(NOTIFICATION_ID) }
    }

    @Suppress("DEPRECATION")
    override fun createNotification(description: String): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "VPN 연결",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                this.description = "지니브라우저의 무료 VPN 이 켜져 있는 동안 보입니다"
                setSound(null, null)
                enableVibration(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(service, CHANNEL_ID)
        } else {
            Notification.Builder(service)
        }
        val launchIntent = service.packageManager.getLaunchIntentForPackage(service.packageName)
        if (launchIntent != null) {
            builder.setContentIntent(
                PendingIntent.getActivity(
                    service, 0, launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        }
        return builder
            .setWhen(0)
            .setShowWhen(false)
            .setSmallIcon(R.drawable.ic_vpn_notify)
            .setContentTitle("지니브라우저 VPN 연결됨")
            .setContentText(
                description.ifBlank {
                    val country = VpnTunnel.serverCountry(service)?.takeIf { it.isNotBlank() }
                    val ip = VpnTunnel.serverIp(service)
                    "VPNGate " + (country ?: "서버") + (if (ip != null) " · " + ip else "") +
                        " · 끄려면 앱 설정에서"
                }
            )
            .setOngoing(true)
            .build()
    }

    override fun updateNotification(notification: Notification) {
        runCatching { notificationManager.notify(NOTIFICATION_ID, notification) }
    }

    companion object {
        const val NOTIFICATION_ID = 99031
        const val CHANNEL_ID = "jini_vpn"
    }
}

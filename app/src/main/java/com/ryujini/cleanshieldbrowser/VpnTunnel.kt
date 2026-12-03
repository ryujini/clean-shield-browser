package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import com.tim.basevpn.state.ConnectionState
import com.tim.openvpn.configuration.OpenVPNConfig
import com.tim.openvpn.connection.OpenVPNConnection
import com.tim.openvpn.service.OpenVPNService

/**
 * 앱 안 VPN 의 **실제** 상태 (v2.3.1, 요구사항 4).
 *
 * 화면에 이 다섯 가지 중 하나만 보입니다. "켜짐" 같은 기억값이 아니라, 엔진이 알려 준
 * 마지막 상태([VpnStatusText.phaseOf])와 기기의 VPN 연결 유무로 정해집니다.
 */
enum class VpnPhase { OFF, CONNECTING, CONNECTED, RECONNECTING, DISCONNECTED, ERROR }

/**
 * 엔진 상태를 화면 글자로 옮기는 순수 계산 (기기 없이 단위 테스트로 고정합니다).
 */
object VpnStatusText {

    /** OpenVPN 3 엔진이 알려 준 상태를 앱의 상태로. */
    fun phaseOf(state: ConnectionState): VpnPhase = when (state) {
        ConnectionState.CONNECTED -> VpnPhase.CONNECTED
        ConnectionState.CONNECTING,
        ConnectionState.READYFORCONNECT,
        ConnectionState.IDLE -> VpnPhase.CONNECTING
        ConnectionState.DISCONNECTING,
        ConnectionState.DISCONNECTED -> VpnPhase.DISCONNECTED
        ConnectionState.PERMISSION_NOT_GRANTED -> VpnPhase.ERROR
    }

    /**
     * 설정 줄·VPN 창에 보여 줄 한 줄.
     * [country]·[ip] 는 지금 붙어 있는 VPNGate 서버입니다(연결됨일 때만 뜻이 있습니다).
     */
    fun label(phase: VpnPhase, country: String?, ip: String?): String = when (phase) {
        VpnPhase.OFF -> "꺼짐"
        VpnPhase.CONNECTING -> "연결 중…"
        VpnPhase.CONNECTED -> {
            val place = country?.takeIf { it.isNotBlank() }
            val address = ip?.takeIf { it.isNotBlank() }
            when {
                place != null && address != null -> "연결됨 · " + place + " · " + address
                address != null -> "연결됨 · " + address
                else -> "연결됨"
            }
        }
        VpnPhase.RECONNECTING -> "다시 연결 중…"
        VpnPhase.DISCONNECTED -> "끊김"
        VpnPhase.ERROR -> "연결 실패"
    }
}

/**
 * 🌐 무료 VPN(VPNGate) — **앱 안에서** 터널을 여는 곳 (v2.3.1, 요구사항 1~6).
 *
 * ## v2.3.0 과 무엇이 다른가
 *
 * v2.3.0 은 `.ovpn` 파일을 만들어 **폰에 설치된 다른 OpenVPN 앱**으로 넘겼습니다. 앱을 떠나야
 * 했고, 연결됐는지도 알 수 없어 "켜짐 · 서버 넘김"이라는 기억값만 보여 줬습니다.
 *
 * v2.3.1 은 `io.github.tim06:openvpn`(OpenVPN 3 코어 `libovpn3.so`, arm64-v8a·armeabi-v7a
 * 미리 빌드된 라이브러리, Apache-2.0)을 앱에 넣고, 그 엔진이 `android.net.VpnService` 위에서
 * 직접 VPNGate 서버와 TLS 핸드셰이크·암호화 터널을 맺습니다. 앱을 벗어나지 않습니다.
 *
 * ## 실제로 하는 일
 *
 * 1. [VpnService.prepare] 로 안드로이드의 VPN 권한 팝업을 한 번 띄웁니다([prepare]).
 * 2. VPNGate CSV 의 `.ovpn` 글을 [VpnProfile] 로 다듬어 엔진에 넘깁니다([connect]).
 * 3. 엔진(`OpenVPNService`, `:openvpn` 프로세스)이 터널을 엽니다.
 * 4. 엔진이 알려 주는 상태를 [VpnStatusText] 로 옮겨 화면에 보여 줍니다.
 * 5. `외부 인터넷 연결` 을 끄면 [disconnect] 로 터널을 즉시 닫습니다(요구사항 6).
 *
 * ## 거짓 상태는 없습니다
 *
 * 이 객체는 "연결됨"을 스스로 만들지 않습니다. 엔진의 `CONNECTED` 이벤트가 왔을 때만
 * [VpnPhase.CONNECTED] 가 되고, 그 뒤에도 기기에 VPN 연결이 실제로 있는지
 * ([vpnTransportUp]) 한 번 더 확인합니다. 엔진이 없거나 실패하면 [VpnPhase.ERROR] 로 남습니다.
 */
object VpnTunnel {

    /** 사용자가 켜 두었는지 (앱을 껐다 켜도 남는 값). */
    const val PREF_ON = "vpn_on"

    /** 마지막으로 고른 서버의 주소. */
    const val PREF_SERVER = "vpn_server_ip"

    /** 마지막으로 고른 서버의 국가 코드. */
    const val PREF_COUNTRY = "vpn_server_country"

    /** 마지막으로 엔진이 알려 준 상태. */
    const val PREF_PHASE = "vpn_phase"

    private var connection: OpenVPNConnection? = null

    /** 지금 프로세스가 아는 상태. 앱을 새로 켜면 저장값에서 되살립니다. */
    private var phase: VpnPhase? = null

    /** 마지막으로 상태가 바뀐 시각 · 연결을 시도한 시각 (자동 전환 판단에 씁니다). */
    private var changedAt: Long = 0L
    private var attemptedAt: Long = 0L

    private val listeners = ArrayList<(VpnPhase) -> Unit>()

    // ------------------------------------------------------------------ 권한

    /**
     * 안드로이드 VPN 권한 팝업을 띄울 필요가 있으면 그 Intent 를, 이미 허용돼 있으면 null 을
     * 돌려줍니다. 부르는 쪽(Activity)이 `startActivityForResult` 로 띄웁니다.
     */
    fun prepare(context: Context): Intent? = try {
        VpnService.prepare(context.applicationContext)
    } catch (t: Throwable) {
        null
    }

    // ------------------------------------------------------------------ 연결

    /**
     * [server] 로 앱 안 터널을 엽니다. 문제가 있으면 그 이유를 돌려줍니다(성공하면 null).
     * VPN 권한은 부르기 전에 [prepare] 로 받아 두어야 합니다.
     */
    fun connect(context: Context, server: VpnGate.Server): String? {
        val app = context.applicationContext
        if (!NetGate.allowed(app)) return NetGate.offMessage()
        val raw = VpnGate.decodeConfig(server.configBase64)
        if (raw.isBlank()) return "서버 설정(.ovpn)을 읽지 못했어요"
        val profile = VpnProfile.normalize(raw, server.ip)

        remember(app, server)
        setOn(app, true)
        markAttempt()
        setPhase(app, VpnPhase.CONNECTING)
        return try {
            bind(app)
            OpenVPNService.startService(
                app,
                OpenVPNConfig(
                    name = "VPNGate " + server.country.ifBlank { "?" } + " " + server.ip,
                    configuration = profile
                ),
                JiniVpnNotification::class.java.name,
                emptyArray()
            )
            null
        } catch (t: Throwable) {
            setPhase(app, VpnPhase.ERROR)
            "VPN 엔진을 시작하지 못했어요 (" + (t.javaClass.simpleName) + ")"
        }
    }

    /** 엔진에 붙어 상태 알림을 받습니다. 이미 붙어 있으면 다시 붙지 않습니다. */
    private fun bind(context: Context) {
        if (connection != null) return
        val conn = OpenVPNConnection(context) { state -> onEngineState(context, state) }
        connection = conn
        // false: 엔진이 "처음엔 끊김"이라고 늘 같은 값을 주므로, 그 값으로 우리 상태를 덮지 않습니다.
        conn.bindService(false)
    }

    private fun onEngineState(context: Context, state: ConnectionState) {
        val next = VpnStatusText.phaseOf(state)
        // 연결됨은 엔진이 알려 줄 때만. 그 밖의 값은 "켜 두겠다"는 뜻이 살아 있을 때만 반영합니다.
        if (next == VpnPhase.DISCONNECTED && !isOn(context)) {
            setPhase(context, VpnPhase.OFF)
            return
        }
        setPhase(context, next)
    }

    /**
     * 터널을 닫습니다. 사용자가 끌 때도, `외부 인터넷 연결` 을 끌 때도 부릅니다(요구사항 6).
     * 엔진 프로세스(`:openvpn`)까지 정리해, 다음 연결이 깨끗한 상태에서 시작하게 합니다.
     */
    fun disconnect(context: Context?) {
        if (context == null) return
        val app = context.applicationContext
        setOn(app, false)
        val conn = connection
        connection = null
        if (conn != null) {
            runCatching { conn.stop() }
            runCatching { conn.stopServiceIfNeed() }
            runCatching { conn.clear() }
        }
        runCatching { app.stopService(Intent(app, OpenVPNService::class.java)) }
        setPhase(app, VpnPhase.OFF)
    }

    // ------------------------------------------------------------------ 상태

    /** 사용자가 VPN 을 켜 두었는지. 외부 인터넷이 꺼져 있으면 꺼진 것으로 봅니다. */
    fun isOn(context: Context?): Boolean {
        if (context == null) return false
        if (!NetGate.allowed(context)) return false
        return try {
            context.getSharedPreferences(NetGate.PREFS, Context.MODE_PRIVATE)
                .getBoolean(PREF_ON, false)
        } catch (t: Throwable) {
            false
        }
    }

    /** 지금 상태. 앱을 새로 켰으면 저장값에서 되살리고, 실제 VPN 연결도 확인합니다. */
    fun phase(context: Context?): VpnPhase {
        if (context == null) return VpnPhase.OFF
        if (!NetGate.allowed(context)) return VpnPhase.OFF
        val known = phase ?: readPhase(context)
        // "연결됨"이라고 기억하고 있어도, 기기에 VPN 연결이 없으면 연결됨이 아닙니다.
        if (known == VpnPhase.CONNECTED && !vpnTransportUp(context)) {
            setPhase(context, VpnPhase.DISCONNECTED)
            return VpnPhase.DISCONNECTED
        }
        return known
    }

    /** 설정 줄에 보여 줄 한 줄. */
    fun statusLabel(context: Context?): String {
        if (context == null) return VpnStatusText.label(VpnPhase.OFF, null, null)
        if (!NetGate.allowed(context)) return "꺼짐 · 외부 인터넷 연결이 꺼져 있어요"
        val now = phase(context)
        if (now == VpnPhase.OFF) return "꺼짐"
        return VpnStatusText.label(now, serverCountry(context), serverIp(context))
    }

    /** 마지막으로 고른 서버의 주소(모르면 null). */
    fun serverIp(context: Context?): String? = prefString(context, PREF_SERVER)

    /** 마지막으로 고른 서버의 국가 코드(모르면 null). */
    fun serverCountry(context: Context?): String? = prefString(context, PREF_COUNTRY)

    fun markAttempt() {
        attemptedAt = System.currentTimeMillis()
    }

    fun lastAttemptAt(): Long = attemptedAt

    fun lastChangeAt(): Long = changedAt

    /** VPN 창이 열려 있는 동안 상태가 바뀌면 바로 알려 줍니다. */
    fun addListener(listener: (VpnPhase) -> Unit) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeListener(listener: (VpnPhase) -> Unit) {
        listeners.remove(listener)
    }

    /**
     * 기기에 VPN 연결이 실제로 있는지. (우리 터널이든 다른 VPN 앱이든, VPN 인터페이스가
     * 잡혀 있으면 true.) "연결됨"이라는 기억값을 그대로 믿지 않기 위한 확인입니다.
     */
    fun vpnTransportUp(context: Context): Boolean {
        return try {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            manager.allNetworks.any { network ->
                manager.getNetworkCapabilities(network)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }
        } catch (t: Throwable) {
            // 확인할 수 없으면 상태를 함부로 바꾸지 않습니다(연결됨 유지).
            true
        }
    }

    private fun setPhase(context: Context, next: VpnPhase) {
        val before = phase
        phase = next
        if (before != next) {
            changedAt = System.currentTimeMillis()
            if (next == VpnPhase.CONNECTED) attemptedAt = changedAt
        }
        prefEdit(context).putString(PREF_PHASE, next.name).apply()
        val snapshot = ArrayList(listeners)
        for (listener in snapshot) {
            runCatching { listener(next) }
        }
    }

    private fun readPhase(context: Context): VpnPhase {
        val name = prefString(context, PREF_PHASE)
        val restored = name?.let { value ->
            VpnPhase.values().firstOrNull { it.name == value }
        } ?: if (isOn(context)) VpnPhase.CONNECTING else VpnPhase.OFF
        phase = restored
        return restored
    }

    private fun remember(context: Context, server: VpnGate.Server) {
        prefEdit(context)
            .putString(PREF_SERVER, server.ip)
            .putString(PREF_COUNTRY, server.country)
            .apply()
    }

    private fun setOn(context: Context?, on: Boolean) {
        if (context == null) return
        prefEdit(context).putBoolean(PREF_ON, on).apply()
    }

    private fun prefString(context: Context?, key: String): String? {
        if (context == null) return null
        return try {
            context.getSharedPreferences(NetGate.PREFS, Context.MODE_PRIVATE).getString(key, null)
        } catch (t: Throwable) {
            null
        }
    }

    private fun prefEdit(context: Context) =
        context.getSharedPreferences(NetGate.PREFS, Context.MODE_PRIVATE).edit()
}

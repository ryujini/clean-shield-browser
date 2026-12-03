package com.ryujini.cleanshieldbrowser

import android.app.ActivityManager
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

    /**
     * v2.3.2 (VPN 수정 1): 연결을 시작한 뒤 이만큼 안에 `연결됨`이 안 오면 스스로 끊습니다.
     *
     * 사용자 신고: v2.3.1 에서 `연결 중…` 에서 멈춘 채 폰 인터넷이 막혔습니다. VpnService 는
     * 터널을 잡았는데 엔진이 붙지 못하면 트래픽이 갈 곳이 없어 먹통이 됩니다. 기다리기만 하지
     * 않고, 시간이 지나면 **끊고 실패 사유를 보여 줍니다**.
     */
    const val CONNECT_TIMEOUT_MS = 20_000L

    /**
     * v2.3.3 (VPN 끊김 수정): `conn.stop()` 을 보낸 뒤 기기의 VPN 인터페이스가 실제로 내려갈 때까지
     * 기다리는 시간. 이 시간 안에 내려가지 않으면 "꺼짐"이라고 적지 않고 실패로 알립니다.
     */
    const val DISCONNECT_WAIT_MS = 3_000L

    /** 위 대기 중 다시 확인하는 간격. */
    private const val DISCONNECT_POLL_MS = 150L

    private var connection: OpenVPNConnection? = null

    /**
     * v2.3.3: 끊는 중인지. 이 동안에는 엔진의 늦은 콜백이 상태를 `꺼짐`/`연결 중` 으로 바꾸지 못합니다.
     */
    @Volatile
    private var tearingDown = false

    /**
     * v2.3.3: 끊기·연결 세대 번호. 끊는 도중에 사용자가 다시 켜면 세대가 바뀌어,
     * 뒤늦게 돌던 정리 작업이 새 터널을 닫아 버리지 않습니다.
     */
    @Volatile
    private var generation = 0

    /** v2.3.3: 끊기는 무거운 확인(최대 3초)을 UI 스레드에서 하지 않도록 도는 실 하나. */
    private val teardown = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "jini-vpn-teardown").apply { isDaemon = true }
    }

    /** 지금 프로세스가 아는 상태. 앱을 새로 켜면 저장값에서 되살립니다. */
    private var phase: VpnPhase? = null

    /** 마지막 실패 사유(사람이 읽을 수 있는 한 줄). 성공하거나 끄면 지웁니다. */
    private var problemText: String? = null

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** [CONNECT_TIMEOUT_MS] 안에 붙지 못하면 끊는 시계. */
    private var timeoutWatch: Runnable? = null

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

        // v2.3.3: 끊던 중이었다면 그 정리 작업이 이 새 연결을 건드리지 않게 세대를 올립니다.
        generation++
        tearingDown = false
        remember(app, server)
        setOn(app, true)
        markAttempt()
        problemText = null
        setPhase(app, VpnPhase.CONNECTING)
        armTimeout(app)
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
            problemText = "VPN 엔진을 시작하지 못했어요 (" + (t.javaClass.simpleName) + ")"
            setPhase(app, VpnPhase.ERROR)
            problemText
        }
    }

    /**
     * v2.3.2: 연결 감시 시계를 켭니다. [CONNECT_TIMEOUT_MS] 안에 `연결됨`이 오지 않으면
     * 터널을 닫아 폰 인터넷을 돌려주고, 실패 사유를 남깁니다(가짜 연결 금지).
     */
    private fun armTimeout(context: Context) {
        cancelTimeout()
        val watch = Runnable { onConnectTimeout(context) }
        timeoutWatch = watch
        main.postDelayed(watch, CONNECT_TIMEOUT_MS)
    }

    private fun cancelTimeout() {
        timeoutWatch?.let { main.removeCallbacks(it) }
        timeoutWatch = null
    }

    private fun onConnectTimeout(context: Context) {
        timeoutWatch = null
        val now = phase ?: readPhase(context)
        if (now != VpnPhase.CONNECTING && now != VpnPhase.RECONNECTING) return
        val app = context.applicationContext
        // 먼저 터널을 닫아야 폰 인터넷이 살아납니다(연결된 척 남겨 두지 않습니다).
        // v2.3.3: 끊기가 비동기가 되었으므로, **다 내려간 뒤에** 사유를 남깁니다.
        disconnect(app) {
            if (isOn(app)) return@disconnect
            problemText = "20초 안에 서버와 연결되지 않아 스스로 끊었어요. [▶ 연결] 로 다시 시도해 주세요"
            setPhase(app, VpnPhase.ERROR)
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
        // v2.3.3: 끊는 중에는 엔진의 늦은 콜백으로 상태를 바꾸지 않습니다(끊김/꺼짐 표시 유지).
        if (tearingDown) return
        // v2.3.2 (VPN 수정 2): 사용자가 끊었으면(켜 둔 값이 false) 엔진이 뒤늦게 보내는
        // IDLE·READYFORCONNECT·CONNECTING 같은 콜백이 와도 **꺼짐** 그대로 둡니다.
        // v2.3.1 은 DISCONNECTED 만 걸러, 끊긴 뒤 `연결 중…` 으로 되돌아가는 일이 있었습니다.
        if (!isOn(context)) {
            // 실패 사유(ERROR)는 엔진이 늦게 보내는 콜백으로 지우지 않습니다.
            if (phase == VpnPhase.ERROR) return
            cancelTimeout()
            setPhase(context, VpnPhase.OFF)
            return
        }
        val next = VpnStatusText.phaseOf(state)
        if (next == VpnPhase.CONNECTED) {
            // 연결됨을 받으면 실패 사유와 감시 시계를 지웁니다(기기에 VPN 이 실제로 있는지는
            // [phase] 가 읽을 때마다 따로 확인합니다).
            problemText = null
            cancelTimeout()
        }
        setPhase(context, next)
    }

    /**
     * 터널을 닫습니다. 사용자가 끌 때도, `외부 인터넷 연결` 을 끌 때도 부릅니다(요구사항 6).
     *
     * ## v2.3.3 — 끊었는데 열쇠 아이콘이 남고 폰 인터넷이 먹통 되던 문제
     *
     * 원인은 세 가지였습니다.
     *  1. 앱이 백그라운드에서 죽었다 다시 켜지면 [connection] 이 null 입니다. 그 상태에서 끄면
     *     `conn.stop()` 을 아예 못 불러, `:openvpn` 프로세스의 `tunFd` 가 닫히지 않았습니다.
     *     → 지금은 `connection` 이 없어도 기기에 VPN 이 올라와 있으면 **새로 바인드한 뒤**
     *       `stop()` 을 보냅니다.
     *  2. `stop()` → `stopServiceIfNeed()` → `clear()` → `stopService()` 를 0ms 간격으로 연달아
     *     불러, AIDL `stop()` 이 끝나기 전에 바인딩이 끊겼습니다.
     *     → 지금은 `stop()` 을 보낸 뒤 기기의 VPN 인터페이스가 내려갈 때까지(최대
     *       [DISCONNECT_WAIT_MS]) 기다린 다음에 정리합니다. 이 대기는 UI 스레드가 아닌
     *       [teardown] 실에서 합니다.
     *  3. 실제 상태를 보지 않고 `꺼짐` 으로 적어, 터널이 남았는데 화면만 꺼짐이었습니다.
     *     → 끝까지 내려가지 않으면 `꺼짐` 이 아니라 [VpnPhase.ERROR] 와 사유를 남기고,
     *       VPN 창이 기기 VPN 설정으로 가는 단추를 보여 줍니다.
     */
    fun disconnect(context: Context?) = disconnect(context, null)

    /** [disconnect] 의 결과(정말 내려갔는지)를 받고 싶을 때. */
    fun disconnect(context: Context?, onDone: ((Boolean) -> Unit)?) {
        if (context == null) return
        val app = context.applicationContext
        cancelTimeout()
        setOn(app, false)
        problemText = null
        val known = connection
        connection = null
        val gen = ++generation
        tearingDown = true
        // 끊는 동안에는 "끊김" 으로 보여 줍니다(곧 꺼짐/실패로 확정됩니다).
        setPhase(app, VpnPhase.DISCONNECTED)
        try {
            teardown.execute { runTeardown(app, known, gen, onDone) }
        } catch (t: Throwable) {
            // 실을 만들 수 없으면 최소한 하던 방식대로 정리합니다(인터넷을 잠그지 않습니다).
            runCatching { known?.stop() }
            runCatching { known?.clear() }
            runCatching { app.stopService(Intent(app, OpenVPNService::class.java)) }
            tearingDown = false
            setPhase(app, if (hostVpnUp(app) == true) VpnPhase.ERROR else VpnPhase.OFF)
        }
    }

    /** 실제 정리 순서. ([teardown] 실에서 돕니다.) */
    private fun runTeardown(
        app: Context,
        known: OpenVPNConnection?,
        gen: Int,
        onDone: ((Boolean) -> Unit)?
    ) {
        var conn = known
        var down = hostVpnUp(app) != true
        try {
            // 1) 붙어 있던 연결이 없으면(앱을 다시 켠 경우 등) 기기에 VPN 이 남아 있을 때만 새로 붙습니다.
            if (conn == null && (!down || serviceAlive(app))) {
                conn = try {
                    OpenVPNConnection(app) { }
                } catch (t: Throwable) {
                    null
                }
                runCatching { conn?.bindService(false) }
            }
            // 2) stop() 을 보내고, 기기의 VPN 인터페이스가 내려갈 때까지 기다립니다.
            val deadline = System.currentTimeMillis() + DISCONNECT_WAIT_MS
            while (!down && System.currentTimeMillis() < deadline && gen == generation) {
                runCatching { conn?.stop() }
                Thread.sleep(DISCONNECT_POLL_MS)
                down = hostVpnUp(app) != true
            }
            // 3) 사용자가 다시 켰으면 여기서 멈춥니다(새 터널을 닫지 않습니다).
            if (gen != generation) return
            // 4) 이제서야 바인딩·서비스를 정리합니다. (순서를 지켜야 tunFd 가 닫힙니다)
            runCatching { conn?.stopServiceIfNeed() }
            runCatching { conn?.clear() }
            runCatching { app.stopService(Intent(app, OpenVPNService::class.java)) }
            if (!down && gen == generation) {
                // stopService 까지 갔는데도 남아 있으면 마지막으로 한 번 더 확인합니다.
                Thread.sleep(DISCONNECT_POLL_MS * 2)
                down = hostVpnUp(app) != true
            }
        } catch (t: Throwable) {
            // 무언가 터져도 기기 상태를 다시 읽어 거짓 표시를 하지 않습니다.
            down = hostVpnUp(app) != true
        }
        val stuck = !down
        main.post {
            if (gen != generation) return@post
            tearingDown = false
            if (stuck) {
                // 터널이 아직 기기에 남아 있습니다 — "꺼짐" 이라고 적지 않습니다.
                problemText = "VPN 이 아직 기기에 남아 있어요. 폰 설정의 VPN 에서 직접 끊어 주세요"
                setPhase(app, VpnPhase.ERROR)
            } else {
                setPhase(app, VpnPhase.OFF)
            }
            runCatching { onDone?.invoke(!stuck) }
        }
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
        // v2.3.3: 끊는 중에는 사용자가 끈 값(false)과 상관없이 실제로 무엇을 하는 중인지 보여 줍니다.
        if (tearingDown) return known
        // v2.3.2 (VPN 수정 2): 사용자가 끊었으면(켜 둔 값이 false) 저장값이 무엇이든 꺼짐입니다.
        // v2.3.1 은 앱을 껐다 켜면 저장된 `연결 중…` 을 그대로 되살렸습니다.
        if (!isOn(context) && known != VpnPhase.ERROR) {
            if (known != VpnPhase.OFF) setPhase(context, VpnPhase.OFF)
            return VpnPhase.OFF
        }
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

    /**
     * 마지막 실패 사유 (v2.3.2). 연결이 실패했거나 스스로 끊었을 때 이유를 한 줄로 돌려줍니다.
     * 실패한 적이 없거나 연결되어 있으면 null 입니다(지어내지 않습니다).
     */
    fun lastProblem(context: Context?): String? {
        if (context == null) return null
        if (phase(context) != VpnPhase.ERROR) return null
        return problemText
    }

    fun markAttempt() {
        attemptedAt = System.currentTimeMillis()
    }

    fun lastAttemptAt(): Long = attemptedAt

    fun lastChangeAt(): Long = changedAt

    /** v2.3.3: 지금 터널을 닫는 중인지 (화면에 "끊는 중…" 을 보여 줄 때). */
    fun isTearingDown(): Boolean = tearingDown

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
    fun vpnTransportUp(context: Context): Boolean = hostVpnUp(context) ?: true

    /**
     * v2.3.3: 기기의 VPN 인터페이스 유무. 확인하지 **못하면 null** 입니다.
     *
     * 끊김 확인에서는 "모름(null)" 과 "올라와 있음(true)" 을 구분해야 합니다. 모르는 것을
     * 올라와 있다고 적으면 매번 실패로 보이고, 내려갔다고 적으면 거짓 꺼짐이 됩니다.
     * 부르는 쪽이 null 을 자기 뜻대로 다룹니다(정리는 그대로 하고, 실패로 몰지 않음).
     */
    fun hostVpnUp(context: Context): Boolean? {
        return try {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return null
            manager.allNetworks.any { network ->
                manager.getNetworkCapabilities(network)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * v2.3.3: `:openvpn` 서비스가 아직 살아 있는지(같은 앱의 서비스라 조회할 수 있습니다).
     * VPN 인터페이스가 이미 내려갔는데 엔진 프로세스만 남은 경우를 놓치지 않기 위한 보조 확인입니다.
     */
    fun serviceAlive(context: Context?): Boolean {
        if (context == null) return false
        return try {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return false
            @Suppress("DEPRECATION")
            manager.getRunningServices(Int.MAX_VALUE).any { info ->
                info.service?.className == OpenVPNService::class.java.name
            }
        } catch (t: Throwable) {
            false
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
        var restored = name?.let { value ->
            VpnPhase.values().firstOrNull { it.name == value }
        } ?: if (isOn(context)) VpnPhase.CONNECTING else VpnPhase.OFF
        // v2.3.2: 앱을 새로 켜면 실패 사유가 없으므로, 저장된 `연결 실패` 는 꺼짐으로 되살립니다.
        if (restored == VpnPhase.ERROR && problemText == null) restored = VpnPhase.OFF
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

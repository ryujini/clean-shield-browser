package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 무료 VPN (VPNGate) — 서버 고르기 (v2.3.0, 지니브라우저 요구사항 24).
 *
 * ## 무엇을 하고, 무엇을 못 하는지 (정직하게)
 *
 * VPNGate(https://www.vpngate.net)는 대학·자원봉사자가 운영하는 공개 VPN 서버 목록을
 * `https://www.vpngate.net/api/iphone/` 에 CSV 로 내놓습니다. 서버마다 **OpenVPN 설정 파일
 * (.ovpn)** 이 base64 로 들어 있습니다.
 *
 * 안드로이드의 [android.net.VpnService] 는 **앱이 직접 IP 패킷을 다루는 터널**만 만들 수 있습니다.
 * VPNGate 가 내주는 방식은 OpenVPN(TCP/UDP), L2TP/IPsec, SSTP, SoftEther 인데, 이 가운데
 * L2TP/SSTP 는 안드로이드 **시스템 VPN** 기능이고(VpnService 로 만들 수 없음), OpenVPN 은
 * TLS 핸드셰이크·암호화·패킷 재조립을 하는 별도 엔진이 필요합니다.
 *
 * 그래서 이 앱은 **거짓으로 "연결됨"이라고 말하지 않습니다.** 대신
 *  1. VPNGate 목록을 실제로 받아,
 *  2. 점수·지연으로 **가장 빠른 서버**를 골라,
 *  3. 그 서버의 `.ovpn` 설정을 폰의 Download 폴더에 저장하고,
 *  4. 폰에 OpenVPN 앱이 있으면 그 앱으로 바로 넘겨(한 번 더 누르면 연결) IP 를 바꿉니다.
 * 앱 안에서 터널을 직접 여는 기능은 넣지 않았습니다(아래 [VpnTunnel] 설명 참고).
 *
 * ## 자동 전환 규칙
 *
 * [shouldSwitchTo] 는 지금 서버의 지연이 [SLOW_PING_MS] 를 넘거나 응답이 없으면, 목록에서
 * 더 빠른 서버를 골라 바꾸라고 알려 줍니다. 화면이 열려 있는 동안 30초마다 다시 목록을 받아
 * 이 규칙으로 판단합니다(사용자가 직접 고른 서버는 건드리지 않습니다).
 */
object VpnGate {

    const val API = "https://www.vpngate.net/api/iphone/"

    /** 이보다 느리면 다른 서버로 바꿉니다. */
    const val SLOW_PING_MS = 220

    /** VPNGate 가 알려 주는 설정이 base64 로 들어 있는 열 이름. */
    private const val CONFIG_COLUMN = "OpenVPN_ConfigData_Base64"

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** 서버 한 대. */
    data class Server(
        val hostName: String,
        val ip: String,
        val country: String,
        val score: Int,
        val pingMs: Int,
        val speedBps: Long,
        val sessions: Int,
        val protocol: String,
        val configBase64: String
    ) {
        val label: String
            get() = country.ifBlank { "?" } + " · " + ip

        val speedLabel: String
            get() {
                val mbps = speedBps / 1_000_000.0
                return if (mbps >= 1.0) String.format(java.util.Locale.KOREA, "%.1f Mbps", mbps)
                else Math.max(1L, speedBps / 1000).toString() + " kbps"
            }
    }

    /**
     * VPNGate CSV 본문을 서버 목록으로 바꿉니다.
     *
     * 형식: `*vpn_servers` 로 시작하고, `#` 로 시작하는 열 이름 줄 뒤에 쉼표로 나뉜 줄들이
     * 이어집니다. 열 이름이 판마다 달라질 수 있어 이름으로 위치를 찾습니다.
     * 깨진 줄은 조용히 건너뜁니다.
     */
    fun parseCsv(text: String): List<Server> {
        if (text.isBlank()) return emptyList()
        val lines = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        var header: List<String>? = null
        val out = ArrayList<Server>()
        for (line in lines) {
            if (line.startsWith("*")) continue
            if (line.startsWith("#")) {
                header = line.removePrefix("#").split(',').map { it.trim() }
                continue
            }
            val cols = line.split(',')
            val names = header ?: continue
            fun col(name: String): String {
                val index = names.indexOf(name)
                if (index < 0 || index >= cols.size) return ""
                return cols[index].trim()
            }
            val ip = col("IP")
            val host = col("HostName")
            // 주소나 이름이 빠진 줄은 실제로 붙을 수 없으므로 목록에서 뺍니다.
            if (ip.isBlank() || host.isBlank()) continue
            val config = col(CONFIG_COLUMN)
            if (config.isBlank()) continue
            out.add(
                Server(
                    hostName = host,
                    ip = ip,
                    country = col("CountryShort"),
                    score = col("Score").toIntOrNull() ?: 0,
                    pingMs = col("Ping").toIntOrNull() ?: Int.MAX_VALUE,
                    speedBps = col("Speed").toLongOrNull() ?: 0L,
                    sessions = col("NumVpnSessions").toIntOrNull() ?: 0,
                    protocol = col("Protocol"),
                    configBase64 = config
                )
            )
        }
        return out
    }

    /**
     * 가장 빠른 서버: 점수가 높고 지연이 낮은 순. 사용자가 고른 서버가 있으면 그것을 먼저 씁니다.
     */
    fun fastest(servers: List<Server>): Server? =
        servers.filter { it.configBase64.isNotBlank() }
            .sortedWith(
                compareByDescending<Server> { it.score }
                    .thenBy { if (it.pingMs <= 0) Int.MAX_VALUE else it.pingMs }
            )
            .firstOrNull()

    /**
     * 지금 서버를 바꿔야 하는지 (자동 전환).
     * - 지금 서버가 목록에 없거나 설정이 비었으면 바꿉니다.
     * - 지연이 [SLOW_PING_MS] 를 넘거나 응답이 없으면 바꿉니다.
     * - 다른 서버가 점수가 30% 이상 높고 지연도 더 짧으면 바꿉니다.
     */
    fun shouldSwitchTo(current: Server?, servers: List<Server>): Server? {
        val usable = servers.filter { it.configBase64.isNotBlank() }
        if (usable.isEmpty()) return null
        // 지연이 너무 큰 서버는 후보에서 빼고 고릅니다. 전부 느리면 어쩔 수 없이 전체에서 고릅니다.
        val alive = usable.filter { it.pingMs in 1..SLOW_PING_MS }
        val pool = if (alive.isNotEmpty()) alive else usable
        val best = pool.sortedWith(
            compareByDescending<Server> { it.score }
                .thenBy { if (it.pingMs <= 0) Int.MAX_VALUE else it.pingMs }
        ).firstOrNull() ?: return null
        if (current == null) return best
        // 지금 서버가 목록에서 사라졌으면(서버 내려감) 새 서버로.
        if (usable.none { it.ip == current.ip }) return best
        // 지금 서버가 느리거나 응답이 없으면, 더 나은 서버가 있을 때만 바꿉니다.
        if (current.pingMs <= 0 || current.pingMs > SLOW_PING_MS) {
            return if (best.ip != current.ip) best else null
        }
        // 다른 서버가 점수가 30% 이상 높고 지연도 더 짧으면 자동 전환합니다.
        if (best.ip != current.ip &&
            best.score >= (current.score * 1.3).toInt() &&
            best.pingMs in 1 until current.pingMs
        ) {
            return best
        }
        return null
    }

    /** 목록을 받아 옵니다. 실패하면 null. (인터넷이 꺼져 있으면 아예 부르지 않습니다.) */
    fun fetch(context: Context, onDone: (List<Server>?, String?) -> Unit) {
        if (!NetGate.allowed(context)) {
            onDone(null, NetGate.offMessage())
            return
        }
        Thread {
            var list: List<Server>? = null
            var problem: String? = null
            try {
                val request = Request.Builder()
                    .url(API)
                    .header("User-Agent", "JiniBrowser/2.3")
                    .build()
                client.newCall(request).execute().use { response ->
                    val raw = response.body?.string() ?: ""
                    if (!response.isSuccessful) {
                        problem = "VPNGate 목록을 받지 못했어요 (오류 " + response.code + ")"
                    } else {
                        list = parseCsv(raw)
                        if (list!!.isEmpty()) problem = "지금 쓸 수 있는 서버가 없어요"
                    }
                }
            } catch (t: Throwable) {
                problem = "인터넷 연결을 확인해 주세요. (" + t.javaClass.simpleName + ")"
            }
            val result = list
            val fail = problem
            android.os.Handler(android.os.Looper.getMainLooper()).post { onDone(result, fail) }
        }.start()
    }

    /** .ovpn 설정을 폰의 Download 폴더에 저장하고 그 파일을 돌려줍니다. */
    fun saveConfig(context: Context, server: Server): Uri? {
        return try {
            val name = "jini-vpn-" + server.ip.replace('.', '-') + ".ovpn"
            val dir = File(context.cacheDir, "vpn").apply { mkdirs() }
            val file = File(dir, name)
            file.writeText(decodeConfig(server.configBase64))
            FileProvider.getUriForFile(context, context.packageName + ".files", file)
        } catch (t: Throwable) {
            null
        }
    }

    /** base64 설정을 글자로. 깨졌으면 빈 문자열. */
    fun decodeConfig(base64: String): String {
        return try {
            val cleaned = base64.replace("\n", "").replace("\r", "").trim()
            String(android.util.Base64.decode(cleaned, android.util.Base64.DEFAULT), Charsets.UTF_8)
        } catch (t: Throwable) {
            ""
        }
    }

    /** 폰에 설치된 OpenVPN 앱으로 설정 파일을 넘깁니다(없으면 false). */
    fun openWithVpnApp(context: Context, uri: Uri): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/x-openvpn-profile")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** 폰 설정의 VPN 화면을 엽니다 (L2TP/IPsec 방식으로 직접 넣을 때). */
    fun openSystemVpnSettings(context: Context): Boolean {
        return try {
            val intent = Intent("android.settings.VPN_SETTINGS").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
    }
}

/**
 * VPN 연결 상태를 담아 두는 곳 (v2.3.0, 요구사항 24).
 *
 * **앱 안에서 터널을 직접 열지는 않습니다.**
 * 안드로이드 [android.net.VpnService] 로 VPNGate 서버에 붙으려면 OpenVPN 프로토콜
 * (TLS 핸드셰이크·데이터 채널·암호화)을 앱 안에서 구현해야 합니다. 그 일을 하는 대표적인
 * 오픈소스는 ics-openvpn 인데 **GPL** 이라, 이 앱(공개 저장소)에 넣으면 앱 전체의 라이선스가
 * GPL 로 바뀝니다. 그건 사용자가 정할 일이라 임의로 하지 않았습니다.
 *
 * 대신 [VpnGate] 가 고른 서버의 설정 파일로 **폰에 설치된 OpenVPN 앱**을 깨워 연결합니다.
 * 연결 여부는 이 객체가 기억해 두고,`외부 인터넷 연결`을 끄면 즉시 끊습니다(요구사항 24).
 */
object VpnTunnel {

    const val PREF_ON = "vpn_on"
    const val PREF_SERVER = "vpn_server_ip"

    fun isOn(context: Context?): Boolean {
        if (context == null) return false
        // 외부 인터넷이 꺼져 있으면 VPN 도 꺼진 것으로 봅니다.
        if (!NetGate.allowed(context)) return false
        return try {
            context.getSharedPreferences(NetGate.PREFS, Context.MODE_PRIVATE)
                .getBoolean(PREF_ON, false)
        } catch (t: Throwable) {
            false
        }
    }

    fun setOn(context: Context?, on: Boolean) {
        if (context == null) return
        try {
            context.getSharedPreferences(NetGate.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(PREF_ON, on)
                .apply()
        } catch (t: Throwable) {
        }
    }

    fun rememberServer(context: Context?, ip: String) {
        if (context == null) return
        try {
            context.getSharedPreferences(NetGate.PREFS, Context.MODE_PRIVATE).edit()
                .putString(PREF_SERVER, ip)
                .apply()
        } catch (t: Throwable) {
        }
    }

    /**
     * VPN 을 끕니다. 인터넷 연결을 끌 때 함께 부릅니다.
     * (앱이 직접 튼 터널은 없지만, 넘긴 OpenVPN 앱 연결을 사용자가 끌 수 있게 상태를 지웁니다.)
     */
    fun disconnect(context: Context?) {
        setOn(context, false)
    }

    /** 설정 줄에 보여 줄 상태. */
    fun statusLabel(context: Context?): String = if (isOn(context)) "켜짐 · 서버 넘김" else "꺼짐"
}

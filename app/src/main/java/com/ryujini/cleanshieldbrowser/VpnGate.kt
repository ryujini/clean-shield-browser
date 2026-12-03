package com.ryujini.cleanshieldbrowser

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 무료 VPN (VPNGate) — 서버 고르기 (v2.3.1, 지니브라우저 요구사항 24).
 *
 * ## 무엇을 하는가
 *
 * VPNGate(https://www.vpngate.net)는 대학·자원봉사자가 운영하는 공개 VPN 서버 목록을
 * `https://www.vpngate.net/api/iphone/` 에 CSV 로 내놓습니다. 서버마다 **OpenVPN 설정 파일**
 * (`.ovpn`, 인증서까지 안에 들어 있음)이 base64 로 들어 있습니다.
 *
 * v2.3.0 은 그 설정을 파일로 만들어 **폰의 다른 OpenVPN 앱**으로 넘겼습니다. v2.3.1 부터는
 * 앱 안 OpenVPN 엔진([VpnTunnel])이 이 설정을 그대로 받아 **앱을 벗어나지 않고** 터널을 엽니다.
 * 그래서 이 객체는 ① 목록을 받고 ② 가장 빠른 서버를 고르고 ③ 설정 글을 풀어 주고
 * ④ 자동 전환 규칙([shouldSwitchTo])을 정하는 일만 합니다.
 *
 * ## 자동 전환 규칙
 *
 * [shouldSwitchTo] 는 지금 서버의 지연이 [SLOW_PING_MS] 를 넘거나 응답이 없으면, 목록에서
 * 더 빠른 서버를 골라 바꾸라고 알려 줍니다. 실제 재연결은 [VpnAutoSwitch] 의 판단을 받아
 * 화면의 감시 루프가 합니다(사용자가 직접 고른 서버도 규칙에 따라 바뀔 수 있습니다).
 */
object VpnGate {

    const val API = "https://www.vpngate.net/api/iphone/"

    /** 이보다 느리면 다른 서버로 바꿉니다. */
    const val SLOW_PING_MS = 220

    /** v2.3.3: 자동 전환은 새 서버가 이만큼(점) 앞설 때만 합니다. */
    const val SWITCH_GAIN = 60

    /** v2.3.3: 점수가 거의 같아도 지연이 이만큼(ms) 짧으면 옮깁니다. */
    const val PING_GAIN_MS = 40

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
     * v2.3.3: 접속자 수(`NumVpnSessions`)를 점수에 반영합니다.
     *
     * VPNGate 목록의 `Score` 는 오래된 신고값이라 접속자가 몰려 느려진 서버도 높게 나옵니다.
     * 사용자 요구대로 **접속자가 많은 혼잡 서버는 감점**하고, 접속자가 적고 속도·지연이 좋은
     * 서버를 앞세웁니다. 접속자 수를 모르면(0) 중간값으로 둡니다.
     */
    fun sessionPoints(sessions: Int): Int = when {
        sessions <= 0 -> 60
        sessions < 10 -> 100
        sessions < 30 -> 80
        sessions < 60 -> 55
        sessions < 120 -> 25
        else -> 0
    }

    /**
     * 서버 한 대의 **실사용 점수** (v2.3.3, 0~550).
     *
     * - 속도(신고값): 최대 300 — 50Mbps 이상은 더 주지 않습니다(그 위는 차이가 안 납니다).
     * - 지연: 최대 150 — [SLOW_PING_MS] 의 두 배를 넘으면 0.
     * - 접속자 수: 최대 100 — [sessionPoints].
     *
     * 목록의 `Score` 는 쓰지 않습니다. 접속자가 몰린 서버가 `Score` 만 높아 뽑히던 문제를
     * 없애기 위해서입니다.
     */
    fun rankScore(server: Server): Int {
        val speedMbps = (server.speedBps / 1_000_000.0).coerceIn(0.0, 50.0)
        val speedPoints = (speedMbps * 6).toInt()
        val pingPoints = if (server.pingMs <= 0) 0 else {
            val span = SLOW_PING_MS * 2
            ((span - server.pingMs).coerceIn(0, span) * 150) / span
        }
        return speedPoints + pingPoints + sessionPoints(server.sessions)
    }

    /** 점수 높은 순, 같으면 지연이 짧은 순. */
    private val bestFirst: Comparator<Server> = compareByDescending<Server> { rankScore(it) }
        .thenBy { if (it.pingMs <= 0) Int.MAX_VALUE else it.pingMs }

    /**
     * 가장 빠른 서버: 속도·지연·접속자 수를 합친 [rankScore] 가 높은 순 (v2.3.3).
     */
    fun fastest(servers: List<Server>): Server? =
        servers.filter { it.configBase64.isNotBlank() }
            .sortedWith(bestFirst)
            .firstOrNull()

    /**
     * v2.3.2 (VPN 수정 3): 한국(KR) 서버인지.
     * 대소문자·앞뒤 공백을 가리지 않고 보고, 빈 값은 한국이 아닌 것으로 봅니다.
     */
    fun isKorea(country: String?): Boolean =
        country?.trim()?.equals("KR", ignoreCase = true) == true

    /**
     * **해외 서버를 빠른 순으로** [limit] 개 (v2.3.2, VPN 수정 3).
     *
     * 사용자 신고: 한국 IP 에서 `music.youtube.com` 이 막혀 해외 IP 가 필요했습니다.
     * v2.3.1 의 서버 목록은 한국 서버가 섞여 있어 고르기 어려웠고, 연결이 끊긴 뒤에는
     * 목록을 다시 받을 방법도 없었습니다. 이제 이 함수가 한국 서버를 빼고 빠른 순으로 골라 주고,
     * VPN 창은 이 목록을 그대로 보여 줍니다(한국 서버는 목록에 넣지 않습니다).
     */
    fun foreignFastest(servers: List<Server>, limit: Int = 5): List<Server> {
        if (limit <= 0) return emptyList()
        return servers
            .filter { it.configBase64.isNotBlank() && !isKorea(it.country) }
            .sortedWith(bestFirst)
            .take(limit)
    }

    /** 해외 서버 중 가장 빠른 한 대. 해외 서버가 없으면 null. */
    fun fastestForeign(servers: List<Server>): Server? = foreignFastest(servers, 1).firstOrNull()

    /**
     * 지금 서버를 바꿔야 하는지 (자동 전환, v2.3.3).
     *
     * - 지금 서버가 목록에 없거나 설정이 비었으면 가장 좋은 서버로 바꿉니다.
     * - 방금 느려서 갈아탄 서버([blocked])로는 되돌아가지 않습니다.
     * - 지연이 [SLOW_PING_MS] 를 넘거나 응답이 없으면 더 나은 서버가 있을 때 바꿉니다.
     * - [measured] 로 실제 속도를 쟀는데 느리다면([VpnSpeedProbe.isSlow]) 더 나은 서버로 바꿉니다.
     * - 그 밖에는 다른 서버가 [SWITCH_GAIN] 점 이상 앞설 때만(또는 지연이 [PING_GAIN_MS] 이상
     *   짧을 때만) 바꿉니다 — 잦은 끊김 방지.
     */
    fun shouldSwitchTo(
        current: Server?,
        servers: List<Server>,
        measured: VpnSpeedProbe.Result? = null,
        blocked: Set<String> = emptySet()
    ): Server? {
        val usable = servers.filter { it.configBase64.isNotBlank() }
        if (usable.isEmpty()) return null
        val candidates = usable.filter { it.ip !in blocked && it.ip != current?.ip }
        if (candidates.isEmpty()) return null
        val best = candidates.sortedWith(bestFirst).first()
        val now = current?.let { one -> usable.firstOrNull { it.ip == one.ip } } ?: return best
        // 방금 느려서 갈아탄 서버는 곧바로 되돌아가지 않습니다.
        if (now.ip in blocked) return best
        // 지금 서버가 느리면(실측 포함) 조금만 나아도 옮깁니다. 그렇지 않으면 확실히 나을 때만.
        val currentSlow = now.pingMs <= 0 || now.pingMs > SLOW_PING_MS ||
            VpnSpeedProbe.isSlow(measured)
        if (currentSlow) {
            return if (betterThan(best, now) || rankScore(best) > rankScore(now)) best else null
        }
        return if (betterThan(best, now)) best else null
    }

    /**
     * 새 서버가 지금 서버보다 **확실히** 나은지.
     *
     * 점수가 [SWITCH_GAIN] 이상 앞서거나, 점수도 앞서면서 지연이 [PING_GAIN_MS] 이상 짧아야 합니다.
     * 조금 나은 정도로 자주 갈아타면 영상이 계속 끊기므로, 확실할 때만 옮깁니다.
     */
    fun betterThan(candidate: Server, current: Server): Boolean {
        if (candidate.ip == current.ip) return false
        val gain = rankScore(candidate) - rankScore(current)
        if (gain >= SWITCH_GAIN) return true
        if (gain <= 0) return false
        val nowPing = if (current.pingMs > 0) current.pingMs else 0
        val newPing = if (candidate.pingMs > 0) candidate.pingMs else Int.MAX_VALUE
        return nowPing - newPing >= PING_GAIN_MS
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
                    .header("User-Agent", "JiniBrowser/2.3.3")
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

    /**
     * 지금 이 기기가 **밖에서 보이는 IP** 를 확인합니다 (v2.3.1).
     *
     * 터널이 제대로 서 있으면 이 값이 VPN 서버 쪽 IP 로 바뀌어 보입니다. 확인에 실패하면
     * null 을 돌려주고, 화면은 그 줄을 아예 숨깁니다(모르는 값을 지어내지 않습니다).
     */
    fun fetchEgressIp(context: Context, onDone: (String?) -> Unit) {
        if (!NetGate.allowed(context)) {
            onDone(null)
            return
        }
        Thread {
            val ip = try {
                val request = Request.Builder()
                    .url("https://api.ipify.org?format=json")
                    .header("User-Agent", "JiniBrowser/2.3.3")
                    .build()
                client.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    val found = Regex("\"ip\"\\s*:\\s*\"([^\"]+)\"").find(body)
                        ?.groupValues?.getOrNull(1)
                        ?.trim()
                    // 주소 모양이 아니면(광고 차단 페이지 등) 확인 실패로 봅니다.
                    if (found != null && android.util.Patterns.IP_ADDRESS.matcher(found).matches()) {
                        found
                    } else {
                        null
                    }
                }
            } catch (t: Throwable) {
                null
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post { onDone(ip) }
        }.start()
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
}

package com.ryujini.cleanshieldbrowser

/**
 * 앱 안 VPN 의 **자동 전환 판단** (v2.3.1 → v2.3.3).
 *
 * 여기서는 "무엇을 할지"만 정하고(순수 계산), 실제로 서비스를 다시 시작하는 일은
 * `MainActivity` 의 감시 루프가 합니다. 그 덕에 기기 없이 단위 테스트로 규칙을 고정할 수 있습니다.
 *
 * ## v2.3.3 에서 더한 것
 * - **실측 속도 반영**: [Input.measured] 로 실제로 받아 본 속도([VpnSpeedProbe.Result])를 받아,
 *   목록 숫자와 상관없이 느려졌으면 더 나은 서버로 갈아탑니다.
 * - **쿨다운 블랙리스트**: [Input.blocked] 에 있는(방금 느려서 갈아탄) 서버는 후보에서 뺍니다.
 * - **해외 서버 우선**: 한국(KR) 서버는 해외 서버가 하나라도 있으면 후보에서 뺍니다.
 */
object VpnAutoSwitch {

    /** 연결이 stuck 되었다고 보고 다른 서버로 갈아타기까지 기다리는 시간. */
    const val STUCK_MS = 45_000L

    /** 끊긴 뒤 다시 붙기까지 기다리는 시간(안드로이드 네트워크가 잦아들 시간을 줍니다). */
    const val RETRY_MS = 20_000L

    /** 서버를 바꾼 뒤 또 바꾸지 않도록 두는 숨 고르기 시간. */
    const val COOLDOWN_MS = 60_000L

    /** 판단에 필요한 지금 모습. */
    data class Input(
        val phase: VpnPhase,
        /** 지금 붙어 있는(붙으려는) 서버. 모르면 null. */
        val current: VpnGate.Server?,
        /** 방금 받아 온 VPNGate 서버 목록. */
        val servers: List<VpnGate.Server>,
        /** 지금 상태가 된 뒤 흐른 시간(ms). */
        val sinceChangeMs: Long,
        /** 마지막으로 연결·전환을 시도한 뒤 흐른 시간(ms). */
        val sinceAttemptMs: Long,
        /** 방금 잰 실제 속도·지연. 아직 안 쟀으면 null. */
        val measured: VpnSpeedProbe.Result? = null,
        /** 한동안 후보에서 뺄 서버 아이피들 (방금 느려서 갈아탄 곳). */
        val blocked: Set<String> = emptySet()
    )

    /**
     * 지금 다시 연결해야 할 서버. 그대로 두어도 되면 null.
     *
     * - 꺼져 있으면(OFF) 아무것도 하지 않습니다.
     * - 연결 중인데 [STUCK_MS] 넘게 그대로면 다른 서버로 갈아탑니다(첫 연결이 안 되는 서버 회피).
     * - 연결됨이면 [COOLDOWN_MS] 가 지난 뒤 [VpnGate.shouldSwitchTo] 규칙(실측 속도 포함)을 따릅니다.
     * - 끊겼으면 [RETRY_MS] 뒤 같은 서버로 다시 붙습니다(없어졌거나 블랙리스트면 가장 좋은 서버로).
     */
    fun decide(input: Input): VpnGate.Server? {
        val usable = candidates(input.servers)
        if (usable.isEmpty()) return null
        return when (input.phase) {
            VpnPhase.OFF -> null
            VpnPhase.CONNECTING, VpnPhase.RECONNECTING -> {
                if (input.sinceChangeMs < STUCK_MS) null
                else {
                    // 지금 서버 말고 다른 곳이 있으면 그쪽으로. 한 대뿐이면 같은 곳으로 한 번 더.
                    val other = VpnGate.fastest(usable.filter { it.ip != input.current?.ip })
                    other ?: VpnGate.fastest(usable)
                }
            }
            VpnPhase.CONNECTED -> {
                if (input.sinceAttemptMs < COOLDOWN_MS) null
                else VpnGate.shouldSwitchTo(
                    current = input.current,
                    servers = usable,
                    measured = input.measured,
                    blocked = input.blocked
                )
            }
            VpnPhase.DISCONNECTED, VpnPhase.ERROR -> {
                if (input.sinceChangeMs < RETRY_MS) null
                else {
                    val same = input.current?.let { current ->
                        usable.firstOrNull { it.ip == current.ip }
                    }
                    same ?: VpnGate.fastest(usable)
                }
            }
        }
    }

    /**
     * 후보 목록: 설정이 있는 서버 중, 해외 서버가 하나라도 있으면 **해외만** 남깁니다
     * (한국 IP 로 막히는 사이트를 우회하려는 사용자 요구).
     */
    fun candidates(servers: List<VpnGate.Server>): List<VpnGate.Server> {
        val usable = servers.filter { it.configBase64.isNotBlank() }
        val foreign = usable.filter { !VpnGate.isKorea(it.country) }
        return if (foreign.isNotEmpty()) foreign else usable
    }
}

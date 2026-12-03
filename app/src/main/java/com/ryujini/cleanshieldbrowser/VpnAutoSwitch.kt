package com.ryujini.cleanshieldbrowser

/**
 * 앱 안 VPN 의 **자동 전환 판단** (v2.3.1, 요구사항 5).
 *
 * v2.3.0 에 있던 [VpnGate.shouldSwitchTo] 규칙(지연이 [VpnGate.SLOW_PING_MS] 를 넘거나, 서버가
 * 목록에서 사라졌거나, 다른 서버가 점수 30% 이상으로 더 빠르면 바꾼다)을 그대로 쓰되,
 * **실제 터널을 다시 여는 일**까지 이어지도록 상태·시간을 함께 봅니다.
 *
 * 여기서는 "무엇을 할지"만 정하고(순수 계산), 실제로 서비스를 다시 시작하는 일은
 * `MainActivity` 의 감시 루프가 합니다. 그 덕에 기기 없이 단위 테스트로 규칙을 고정할 수 있습니다.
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
        val sinceAttemptMs: Long
    )

    /**
     * 지금 다시 연결해야 할 서버. 그대로 두어도 되면 null.
     *
     * - 꺼져 있으면(OFF) 아무것도 하지 않습니다.
     * - 연결 중인데 [STUCK_MS] 넘게 그대로면 다른 서버로 갈아탑니다(첫 연결이 안 되는 서버 회피).
     * - 연결됨이면 [COOLDOWN_MS] 가 지난 뒤 [VpnGate.shouldSwitchTo] 규칙을 따릅니다.
     * - 끊겼으면 [RETRY_MS] 뒤 같은 서버로 다시 붙습니다(없어졌으면 가장 빠른 서버로).
     */
    fun decide(input: Input): VpnGate.Server? {
        val usable = input.servers.filter { it.configBase64.isNotBlank() }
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
                else VpnGate.shouldSwitchTo(input.current, usable)
            }
            VpnPhase.DISCONNECTED, VpnPhase.ERROR -> {
                if (input.sinceChangeMs < RETRY_MS) null
                else {
                    val same = input.current?.let { current -> usable.firstOrNull { it.ip == current.ip } }
                    same ?: VpnGate.fastest(usable)
                }
            }
        }
    }
}

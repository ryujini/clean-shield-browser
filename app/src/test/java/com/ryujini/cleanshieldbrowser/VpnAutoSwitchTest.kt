package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 앱 안 VPN 자동 전환 판단 (v2.3.1 → v2.3.3).
 *
 * v2.3.0 은 `.ovpn` 을 다른 앱에 넘겼기 때문에 "바꿔라"는 판단이 실제 재연결로 이어지지
 * 않았습니다. 이제는 이 판단이 곧 **앱 안 터널의 재연결**이므로, 규칙을 기기 없이 고정합니다.
 *
 * v2.3.3 에서 더한 것: 실측 속도([VpnSpeedProbe.Result]) 반영, 쿨다운 블랙리스트, 해외 서버 우선.
 */
class VpnAutoSwitchTest {

    private fun server(
        ip: String,
        ping: Int = 30,
        speed: Long = 10_000_000L,
        sessions: Int = 10,
        country: String = "JP"
    ): VpnGate.Server = VpnGate.Server(
        hostName = "public-vpn-$ip",
        ip = ip,
        country = country,
        score = 0,
        pingMs = ping,
        speedBps = speed,
        sessions = sessions,
        protocol = "tcp",
        configBase64 = "AAAA"
    )

    private fun input(
        phase: VpnPhase,
        current: VpnGate.Server?,
        servers: List<VpnGate.Server>,
        sinceChangeMs: Long = 120_000L,
        sinceAttemptMs: Long = 120_000L,
        measured: VpnSpeedProbe.Result? = null,
        blocked: Set<String> = emptySet()
    ) = VpnAutoSwitch.Input(
        phase, current, servers, sinceChangeMs, sinceAttemptMs, measured, blocked
    )

    @Test
    fun offDoesNothing() {
        assertNull(VpnAutoSwitch.decide(input(VpnPhase.OFF, server("1.1.1.1"), listOf(server("1.1.1.1")))))
    }

    @Test
    fun healthyConnectionStaysPut() {
        val a = server("1.1.1.1", ping = 20)
        assertNull(VpnAutoSwitch.decide(input(VpnPhase.CONNECTED, a, listOf(a))))
    }

    @Test
    fun slowServerIsSwappedForAFasterOne() {
        val slow = server("1.1.1.1", ping = 480)
        val fast = server("2.2.2.2", ping = 20)
        assertEquals(fast, VpnAutoSwitch.decide(input(VpnPhase.CONNECTED, slow, listOf(slow, fast))))
    }

    @Test
    fun measuredSlowConnectionMovesToABetterServer() {
        val current = server("1.1.1.1", ping = 25)
        val better = server("2.2.2.2", ping = 18)
        val slowDownload = VpnSpeedProbe.Result(kbps = 90, latencyMs = 800, at = 0L)
        assertNull(
            "실측값이 없으면 목록 숫자만으로는 조금 나은 곳으로 옮기지 않습니다",
            VpnAutoSwitch.decide(input(VpnPhase.CONNECTED, current, listOf(current, better)))
        )
        assertEquals(
            better,
            VpnAutoSwitch.decide(input(VpnPhase.CONNECTED, current, listOf(current, better), measured = slowDownload))
        )
    }

    @Test
    fun crowdedCurrentServerLosesToAFreeOne() {
        val crowded = server("1.1.1.1", ping = 25, sessions = 350)
        val free = server("2.2.2.2", ping = 25, sessions = 2)
        assertEquals(free, VpnAutoSwitch.decide(input(VpnPhase.CONNECTED, crowded, listOf(crowded, free))))
    }

    @Test
    fun noSwapBeforeTheCooldown() {
        val slow = server("1.1.1.1", ping = 480)
        val fast = server("2.2.2.2", ping = 20)
        assertNull(
            VpnAutoSwitch.decide(
                input(VpnPhase.CONNECTED, slow, listOf(slow, fast), sinceAttemptMs = VpnAutoSwitch.COOLDOWN_MS - 1)
            )
        )
    }

    @Test
    fun serverThatVanishedFromTheListIsReplaced() {
        val gone = server("3.3.3.3", ping = 15)
        val other = server("4.4.4.4", ping = 40)
        assertEquals(other, VpnAutoSwitch.decide(input(VpnPhase.CONNECTED, gone, listOf(other))))
    }

    @Test
    fun blacklistedServerIsSkipped() {
        // 방금 느려서 갈아탄 서버(블랙리스트)는 후보에서 빠집니다.
        val slow = server("1.1.1.1", ping = 500)
        val blockedBest = server("2.2.2.2", ping = 20)
        val nextBest = server("3.3.3.3", ping = 60)
        // 지금 서버가 느리므로 갈아타되, 블랙리스트에 있는 2.2.2.2 는 고르지 않습니다.
        assertEquals(
            nextBest,
            VpnAutoSwitch.decide(
                input(VpnPhase.CONNECTED, slow, listOf(slow, blockedBest, nextBest), blocked = setOf("2.2.2.2"))
            )
        )
        // 지금 서버가 블랙리스트에 있으면 다른 곳으로 옮깁니다.
        assertEquals(
            blockedBest,
            VpnAutoSwitch.decide(
                input(VpnPhase.CONNECTED, slow, listOf(slow, blockedBest), blocked = setOf("1.1.1.1"))
            )
        )
    }

    @Test
    fun koreanServersAreNotPickedWhenForeignOnesExist() {
        val current = server("1.1.1.1", ping = 480, country = "KR")
        val krFast = server("2.2.2.2", ping = 5, country = "KR")
        val jp = server("3.3.3.3", ping = 60, country = "JP")
        assertEquals(
            "해외 서버가 있으면 한국 서버로는 가지 않습니다",
            jp,
            VpnAutoSwitch.decide(input(VpnPhase.CONNECTED, current, listOf(current, krFast, jp)))
        )
    }

    @Test
    fun connectingGetsTimeBeforeBeingAbandoned() {
        val a = server("1.1.1.1", ping = 60)
        val b = server("2.2.2.2", ping = 20)
        assertNull(
            VpnAutoSwitch.decide(
                input(VpnPhase.CONNECTING, a, listOf(a, b), sinceChangeMs = VpnAutoSwitch.STUCK_MS - 1)
            )
        )
        assertEquals(
            b,
            VpnAutoSwitch.decide(
                input(VpnPhase.CONNECTING, a, listOf(a, b), sinceChangeMs = VpnAutoSwitch.STUCK_MS)
            )
        )
    }

    @Test
    fun reconnectingUsesTheSameRuleAsConnecting() {
        val a = server("1.1.1.1", ping = 60)
        val b = server("2.2.2.2", ping = 20)
        assertEquals(
            b,
            VpnAutoSwitch.decide(
                input(VpnPhase.RECONNECTING, a, listOf(a, b), sinceChangeMs = VpnAutoSwitch.STUCK_MS)
            )
        )
    }

    @Test
    fun droppedTunnelIsReopenedOnTheSameServerFirst() {
        val a = server("1.1.1.1", ping = 90)
        val b = server("2.2.2.2", ping = 20)
        assertNull(
            VpnAutoSwitch.decide(
                input(VpnPhase.DISCONNECTED, a, listOf(a, b), sinceChangeMs = VpnAutoSwitch.RETRY_MS - 1)
            )
        )
        assertEquals(
            a,
            VpnAutoSwitch.decide(
                input(VpnPhase.DISCONNECTED, a, listOf(a, b), sinceChangeMs = VpnAutoSwitch.RETRY_MS)
            )
        )
    }

    @Test
    fun droppedTunnelFallsBackToFastestWhenItsServerIsGone() {
        val gone = server("3.3.3.3")
        val fastest = server("5.5.5.5", ping = 10)
        assertEquals(
            fastest,
            VpnAutoSwitch.decide(
                input(VpnPhase.ERROR, gone, listOf(server("4.4.4.4", ping = 200), fastest), sinceChangeMs = VpnAutoSwitch.RETRY_MS)
            )
        )
    }

    @Test
    fun emptyListDecidesNothing() {
        val a = server("1.1.1.1")
        assertNull(VpnAutoSwitch.decide(input(VpnPhase.CONNECTED, a, emptyList())))
        assertNull(VpnAutoSwitch.decide(input(VpnPhase.DISCONNECTED, a, emptyList())))
    }

    @Test
    fun serversWithoutConfigAreIgnored() {
        val a = server("1.1.1.1")
        val empty = a.copy(ip = "9.9.9.9", configBase64 = "")
        assertNull(VpnAutoSwitch.decide(input(VpnPhase.DISCONNECTED, a, listOf(empty), sinceChangeMs = 999_999L)))
    }

    @Test
    fun candidatesPreferForeignServers() {
        val kr = server("1.1.1.1", country = "KR")
        val jp = server("2.2.2.2", country = "JP")
        assertEquals(listOf(jp), VpnAutoSwitch.candidates(listOf(kr, jp)))
        assertEquals("해외가 하나도 없으면 한국도 씁니다", listOf(kr), VpnAutoSwitch.candidates(listOf(kr)))
        assertTrue(VpnAutoSwitch.candidates(emptyList()).isEmpty())
    }
}

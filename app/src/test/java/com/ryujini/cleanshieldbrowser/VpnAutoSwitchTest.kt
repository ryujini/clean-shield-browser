package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 앱 안 VPN 자동 전환 판단 (v2.3.1, 요구사항 5).
 *
 * v2.3.0 은 `.ovpn` 을 다른 앱에 넘겼기 때문에 "바꿔라"는 판단이 실제 재연결로 이어지지
 * 않았습니다. 이제는 이 판단이 곧 **앱 안 터널의 재연결**이므로, 규칙을 기기 없이 고정합니다.
 */
class VpnAutoSwitchTest {

    private fun server(ip: String, score: Int = 1000, ping: Int = 30): VpnGate.Server =
        VpnGate.Server(
            hostName = "public-vpn-$ip",
            ip = ip,
            country = "JP",
            score = score,
            pingMs = ping,
            speedBps = 10_000_000L,
            sessions = 10,
            protocol = "tcp",
            configBase64 = "AAAA"
        )

    private fun input(
        phase: VpnPhase,
        current: VpnGate.Server?,
        servers: List<VpnGate.Server>,
        sinceChangeMs: Long = 120_000L,
        sinceAttemptMs: Long = 120_000L
    ) = VpnAutoSwitch.Input(phase, current, servers, sinceChangeMs, sinceAttemptMs)

    @Test
    fun offDoesNothing() {
        assertNull(VpnAutoSwitch.decide(input(VpnPhase.OFF, server("1.1.1.1"), listOf(server("1.1.1.1")))))
    }

    @Test
    fun healthyConnectionStaysPut() {
        val a = server("1.1.1.1", score = 1000, ping = 20)
        assertNull(VpnAutoSwitch.decide(input(VpnPhase.CONNECTED, a, listOf(a))))
    }

    @Test
    fun slowServerIsSwappedForAFasterOne() {
        val slow = server("1.1.1.1", score = 900, ping = 480)
        val fast = server("2.2.2.2", score = 2000, ping = 20)
        assertEquals(fast, VpnAutoSwitch.decide(input(VpnPhase.CONNECTED, slow, listOf(slow, fast))))
    }

    @Test
    fun noSwapBeforeTheCooldown() {
        val slow = server("1.1.1.1", score = 900, ping = 480)
        val fast = server("2.2.2.2", score = 2000, ping = 20)
        assertNull(
            VpnAutoSwitch.decide(
                input(VpnPhase.CONNECTED, slow, listOf(slow, fast), sinceAttemptMs = VpnAutoSwitch.COOLDOWN_MS - 1)
            )
        )
    }

    @Test
    fun serverThatVanishedFromTheListIsReplaced() {
        val gone = server("3.3.3.3", score = 5000, ping = 15)
        val other = server("4.4.4.4", score = 1200, ping = 40)
        assertEquals(other, VpnAutoSwitch.decide(input(VpnPhase.CONNECTED, gone, listOf(other))))
    }

    @Test
    fun muchBetterServerWithLowerPingWins() {
        val current = server("1.1.1.1", score = 1000, ping = 50)
        val better = server("2.2.2.2", score = 2000, ping = 30)
        assertEquals(better, VpnAutoSwitch.decide(input(VpnPhase.CONNECTED, current, listOf(current, better))))
    }

    @Test
    fun connectingGetsTimeBeforeBeingAbandoned() {
        val a = server("1.1.1.1")
        val b = server("2.2.2.2", score = 3000)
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
        val a = server("1.1.1.1")
        val b = server("2.2.2.2", score = 3000)
        assertEquals(
            b,
            VpnAutoSwitch.decide(
                input(VpnPhase.RECONNECTING, a, listOf(a, b), sinceChangeMs = VpnAutoSwitch.STUCK_MS)
            )
        )
    }

    @Test
    fun droppedTunnelIsReopenedOnTheSameServerFirst() {
        val a = server("1.1.1.1", score = 900)
        val b = server("2.2.2.2", score = 3000)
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
        val fastest = server("5.5.5.5", score = 4000)
        assertEquals(
            fastest,
            VpnAutoSwitch.decide(
                input(VpnPhase.ERROR, gone, listOf(server("4.4.4.4", score = 100), fastest), sinceChangeMs = VpnAutoSwitch.RETRY_MS)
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
}

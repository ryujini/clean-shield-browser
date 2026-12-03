package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 무료 VPN(VPNGate) 서버 고르기 규칙 검증 (v2.3.0 → v2.3.3).
 *
 * 실제 서버에 붙는 일은 기기가 있어야 하지만, **목록 읽기 · 가장 빠른 서버 고르기 ·
 * 자동 전환 판단**은 순수 계산이라 여기서 고정해 둡니다.
 *
 * v2.3.3 부터는 VPNGate 의 `Score` 대신 **속도·지연·접속자 수** 로 고릅니다. 접속자가 몰린
 * 혼잡 서버가 `Score` 만 높아 뽑히던 문제를 없애기 위해서입니다.
 */
class VpnGateCsvTest {

    private fun csv(vararg rows: String): String {
        return buildString {
            append("*vpn_servers\n")
            append("#HostName,IP,Score,Ping,Speed,CountryShort,NumVpnSessions,Protocol,OpenVPN_ConfigData_Base64\n")
            for (row in rows) append(row).append('\n')
            append("*\n")
        }
    }

    private fun server(
        ip: String,
        score: Int = 0,
        ping: Int,
        speed: Long = 50_000_000L,
        sessions: Int = 12,
        config: String = "AAAA"
    ): VpnGate.Server =
        VpnGate.Server(
            hostName = "vpn" + ip.filter { it.isDigit() } + ".opengw.net",
            ip = ip,
            country = "JP",
            score = score,
            pingMs = ping,
            speedBps = speed,
            sessions = sessions,
            protocol = "tcp",
            configBase64 = config
        )

    @Test
    fun emptyTextMeansNoServers() {
        assertTrue(VpnGate.parseCsv("").isEmpty())
        assertTrue(VpnGate.parseCsv("*vpn_servers\n*").isEmpty())
    }

    @Test
    fun parsesColumnsByName() {
        val text = csv("vpn1.opengw.net,1.2.3.4,12345,38,9000000,JP,7,tcp,QUJD")
        val list = VpnGate.parseCsv(text)
        assertEquals(1, list.size)
        val one = list[0]
        assertEquals("1.2.3.4", one.ip)
        assertEquals("vpn1.opengw.net", one.hostName)
        assertEquals(12345, one.score)
        assertEquals(38, one.pingMs)
        assertEquals(7, one.sessions)
        assertEquals("QUJD", one.configBase64)
    }

    @Test
    fun skipsRowsWithoutConfigOrAddress() {
        val text = csv(
            "a.opengw.net,1.1.1.1,100,20,1000,JP,1,tcp,",     // 설정 없음
            ",2.2.2.2,100,20,1000,JP,1,tcp,QUJD",             // IP·호스트 없음
            "c.opengw.net,3.3.3.3,100,20,1000,JP,1,tcp,QUJD"   // 정상
        )
        val list = VpnGate.parseCsv(text)
        assertEquals(1, list.size)
        assertEquals("3.3.3.3", list[0].ip)
    }

    @Test
    fun crowdedServerIsPenalised() {
        // 접속자 수가 적은 쪽이 점수가 높고, 많은 쪽은 감점됩니다.
        assertTrue(VpnGate.sessionPoints(3) > VpnGate.sessionPoints(40))
        assertTrue(VpnGate.sessionPoints(40) > VpnGate.sessionPoints(400))
        assertTrue("모르는 값(0)은 중간", VpnGate.sessionPoints(0) in 1..99)
    }

    @Test
    fun fastestPrefersFewerSessionsWhenSpeedAndPingAreClose() {
        val list = listOf(
            // VPNGate Score 는 이 서버가 훨씬 높지만 접속자가 320명이라 혼잡합니다.
            server("1.1.1.1", score = 9_999_999, ping = 30, sessions = 320),
            server("2.2.2.2", score = 1_000, ping = 35, sessions = 4)
        )
        assertEquals("2.2.2.2", VpnGate.fastest(list)?.ip)
    }

    @Test
    fun fastestBreaksTiesByPing() {
        val list = listOf(
            server("1.1.1.1", ping = 200),
            server("2.2.2.2", ping = 40),
            server("3.3.3.3", ping = 90)
        )
        assertEquals("2.2.2.2", VpnGate.fastest(list)?.ip)
    }

    @Test
    fun fastestIgnoresServerWithoutConfig() {
        val list = listOf(
            server("1.1.1.1", ping = 1, config = ""),
            server("2.2.2.2", ping = 90)
        )
        assertEquals("2.2.2.2", VpnGate.fastest(list)?.ip)
    }

    @Test
    fun switchesWhenCurrentIsSlow() {
        val current = server("1.1.1.1", ping = 500)
        val list = listOf(current, server("2.2.2.2", ping = 40))
        assertEquals("2.2.2.2", VpnGate.shouldSwitchTo(current, list)?.ip)
    }

    @Test
    fun switchesWhenCurrentDisappears() {
        val current = server("9.9.9.9", ping = 20)
        val list = listOf(server("2.2.2.2", ping = 40))
        assertEquals("2.2.2.2", VpnGate.shouldSwitchTo(current, list)?.ip)
    }

    @Test
    fun keepsFastCurrentServer() {
        val current = server("2.2.2.2", ping = 30)
        val list = listOf(current, server("1.1.1.1", ping = 28))
        // 점수가 크게 앞서지 않으면 굳이 바꾸지 않습니다(연결이 끊기는 편이 더 나쁩니다).
        assertNull(VpnGate.shouldSwitchTo(current, list))
    }

    @Test
    fun measuredSlowMakesItSwitchToABetterServer() {
        val current = server("2.2.2.2", ping = 30)
        val better = server("1.1.1.1", ping = 20)
        assertNull("실측값이 없으면 그대로 둡니다", VpnGate.shouldSwitchTo(current, listOf(current, better)))
        val slow = VpnSpeedProbe.Result(kbps = 120, latencyMs = 900, at = 0L)
        assertEquals(
            "실제로 느리면 더 나은 서버로 갑니다",
            "1.1.1.1",
            VpnGate.shouldSwitchTo(current, listOf(current, better), measured = slow)?.ip
        )
    }

    @Test
    fun blockedServerIsNotChosenAgain() {
        val current = server("2.2.2.2", ping = 30)
        val other = server("1.1.1.1", ping = 20)
        // 방금 느려서 갈아탄 지금 서버는 블랙리스트에 있어 다시 붙지 않고, 다른 곳으로 갑니다.
        val target = VpnGate.shouldSwitchTo(current, listOf(current, other), blocked = setOf("2.2.2.2"))
        assertEquals("1.1.1.1", target?.ip)
        // 다른 후보가 하나도 없으면 그대로 둡니다(연결을 끊지 않습니다).
        assertNull(VpnGate.shouldSwitchTo(current, listOf(current), blocked = setOf("2.2.2.2")))
    }

    @Test
    fun noServersMeansNoSwitch() {
        val current = server("1.1.1.1", ping = 900)
        assertNull(VpnGate.shouldSwitchTo(current, emptyList()))
    }
}

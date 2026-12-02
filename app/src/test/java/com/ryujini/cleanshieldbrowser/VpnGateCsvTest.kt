package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 무료 VPN(VPNGate) 서버 고르기 규칙 검증 (v2.3.0, 요구사항 24).
 *
 * 실제 서버에 붙는 일은 기기가 있어야 하지만, **목록 읽기 · 가장 빠른 서버 고르기 ·
 * 자동 전환 판단**은 순수 계산이라 여기서 고정해 둡니다.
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

    private fun server(ip: String, score: Int, ping: Int, config: String = "AAAA"): VpnGate.Server =
        VpnGate.Server(
            hostName = "vpn" + ip.filter { it.isDigit() } + ".opengw.net",
            ip = ip,
            country = "JP",
            score = score,
            pingMs = ping,
            speedBps = 50_000_000L,
            sessions = 12,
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
    fun fastestIsHighestScoreThenLowestPing() {
        val list = listOf(
            server("1.1.1.1", score = 900, ping = 200),
            server("2.2.2.2", score = 900, ping = 40),
            server("3.3.3.3", score = 500, ping = 10)
        )
        assertEquals("2.2.2.2", VpnGate.fastest(list)?.ip)
    }

    @Test
    fun fastestIgnoresServerWithoutConfig() {
        val list = listOf(
            server("1.1.1.1", score = 9999, ping = 1, config = ""),
            server("2.2.2.2", score = 100, ping = 90)
        )
        assertEquals("2.2.2.2", VpnGate.fastest(list)?.ip)
    }

    @Test
    fun switchesWhenCurrentIsSlow() {
        val current = server("1.1.1.1", score = 900, ping = 500)
        val list = listOf(current, server("2.2.2.2", score = 800, ping = 40))
        assertEquals("2.2.2.2", VpnGate.shouldSwitchTo(current, list)?.ip)
    }

    @Test
    fun switchesWhenCurrentDisappears() {
        val current = server("9.9.9.9", score = 900, ping = 20)
        val list = listOf(server("2.2.2.2", score = 700, ping = 40))
        assertEquals("2.2.2.2", VpnGate.shouldSwitchTo(current, list)?.ip)
    }

    @Test
    fun keepsFastCurrentServer() {
        val current = server("2.2.2.2", score = 900, ping = 30)
        val list = listOf(current, server("1.1.1.1", score = 950, ping = 28))
        // 점수가 30% 넘게 높지 않으면 굳이 바꾸지 않습니다(연결이 끊기는 편이 더 나쁩니다).
        assertNull(VpnGate.shouldSwitchTo(current, list))
    }

    @Test
    fun noServersMeansNoSwitch() {
        val current = server("1.1.1.1", score = 10, ping = 900)
        assertNull(VpnGate.shouldSwitchTo(current, emptyList()))
    }
}

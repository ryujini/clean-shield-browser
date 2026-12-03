package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 앱 안 VPN 설정 다듬기 검증 (v2.3.1, 요구사항 1·2).
 *
 * VPNGate 가 내준 `.ovpn` 글을 OpenVPN 3 엔진에 그대로 넘기기 전에,
 *  - 줄바꿈·끝줄을 정리하고,
 *  - `remote` 를 **골라 둔 서버**로 맞추고(포트·방식은 살림),
 *  - `client`·`dev tun` 이 빠졌으면 넣는지
 * 를 기기 없이 고정해 둡니다. 나머지 줄은 한 줄도 바뀌면 안 됩니다.
 */
class VpnProfileTest {

    private val gateConfig = """
        dev tun
        proto tcp
        remote 219.100.37.198 443
        cipher AES-128-CBC
        data-ciphers AES-128-CBC
        auth SHA1
        resolv-retry infinite
        nobind
        persist-key
        persist-tun
        client
        verb 3
        <ca>
        AAAA
        </ca>
    """.trimIndent()

    @Test
    fun vpnGateConfigKeepsAllItsLines() {
        val out = VpnProfile.normalize(gateConfig, "219.100.37.198")
        for (line in listOf("cipher AES-128-CBC", "data-ciphers AES-128-CBC", "auth SHA1", "client", "dev tun")) {
            assertTrue("빠진 줄: $line", out.lines().contains(line))
        }
        assertTrue(out.contains("<ca>"))
        assertTrue(out.contains("</ca>"))
    }

    @Test
    fun remoteIsRewrittenToTheChosenServerAndKeepsPortAndProtocol() {
        val out = VpnProfile.normalize(gateConfig, "203.0.113.9")
        assertTrue(out.lines().contains("remote 203.0.113.9 443 tcp"))
        assertFalse(out.contains("219.100.37.198"))
        assertEquals(1, out.lines().count { it.trim().startsWith("remote ") })
    }

    @Test
    fun udpServerKeepsItsOwnPortAndProtocol() {
        val udp = "client\ndev tun\nremote 1.2.3.4 1194 udp\ncipher AES-128-CBC\n"
        val out = VpnProfile.normalize(udp, "5.6.7.8")
        assertTrue(out.lines().contains("remote 5.6.7.8 1194 udp"))
    }

    @Test
    fun missingRemoteIsAddedRightAfterClient() {
        val out = VpnProfile.normalize("client\ncipher AES-128-CBC\n", "9.9.9.9")
        val lines = out.lines()
        assertTrue(lines.contains("remote 9.9.9.9 443 tcp"))
        assertTrue(
            "remote 는 client 뒤·다른 지시 앞에 와야 합니다",
            lines.indexOf("remote 9.9.9.9 443 tcp") < lines.indexOf("cipher AES-128-CBC")
        )
    }

    @Test
    fun duplicateRemoteLinesCollapseToOne() {
        val two = "client\nremote 1.1.1.1 443 tcp\nremote 2.2.2.2 443 tcp\n"
        val out = VpnProfile.normalize(two, "2.2.2.2")
        assertEquals(1, out.lines().count { it.trim().startsWith("remote ") })
    }

    @Test
    fun windowsLineEndingsBecomePlainNewlines() {
        val crlf = "client\r\ndev tun\r\nremote 1.2.3.4 443 tcp\r\n"
        val out = VpnProfile.normalize(crlf, "1.2.3.4")
        assertFalse(out.contains("\r"))
        assertTrue(out.endsWith("\n"))
        assertFalse(out.endsWith("\n\n"))
    }

    @Test
    fun clientAndDevTunAreAddedWhenMissing() {
        val bare = "remote 1.2.3.4 443 tcp\ncipher AES-128-CBC\n"
        val out = VpnProfile.normalize(bare, "1.2.3.4")
        assertTrue(out.lines().contains("client"))
        assertTrue(out.lines().contains("dev tun"))
    }

    @Test
    fun emptyConfigStaysEmpty() {
        assertEquals("", VpnProfile.normalize("", "1.2.3.4"))
        assertEquals("", VpnProfile.normalize("   \n\n ", "1.2.3.4"))
    }

    @Test
    fun remoteHostIsReadBack() {
        val out = VpnProfile.normalize(gateConfig, "198.51.100.7")
        assertEquals("198.51.100.7", VpnProfile.remoteHost(out))
        assertNull(VpnProfile.remoteHost("client\ndev tun\n"))
    }
}

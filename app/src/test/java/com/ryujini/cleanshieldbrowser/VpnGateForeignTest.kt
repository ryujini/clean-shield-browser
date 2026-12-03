package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.3.2 (VPN 수정 3): 유튜브 뮤직 우회용 **해외 서버 빠른 순 5곳** 고르기.
 *
 * 한국 IP 에서 `music.youtube.com` 이 막혀 해외 IP 가 필요한데, v2.3.1 목록에는 한국 서버가
 * 섞여 있어 고르기 어려웠습니다. 이제 한국(KR) 서버를 빼고 점수·지연 순으로 5곳만 보여 줍니다.
 */
class VpnGateForeignTest {

    private fun server(ip: String, country: String, score: Int, ping: Int, config: String = "Y29uZmln") =
        VpnGate.Server(
            hostName = "host-" + ip,
            ip = ip,
            country = country,
            score = score,
            pingMs = ping,
            speedBps = 1_000_000L,
            sessions = 1,
            protocol = "TCP",
            configBase64 = config
        )

    @Test
    fun koreaIsRecognisedWhateverTheCase() {
        assertTrue(VpnGate.isKorea("KR"))
        assertTrue(VpnGate.isKorea(" kr "))
        assertFalse(VpnGate.isKorea("JP"))
        assertFalse(VpnGate.isKorea(""))
        assertFalse(VpnGate.isKorea(null))
    }

    @Test
    fun koreanServersAreLeftOut() {
        val list = listOf(
            server("1.1.1.1", "KR", 9_000_000, 10),
            server("2.2.2.2", "JP", 5_000, 80)
        )
        val top = VpnGate.foreignFastest(list, 5)
        assertEquals(1, top.size)
        assertEquals("2.2.2.2", top[0].ip)
        assertEquals("2.2.2.2", VpnGate.fastestForeign(list)?.ip)
    }

    @Test
    fun fastestFiveByScoreThenPing() {
        val list = (1..8).map { i ->
            server("9.9.9.$i", if (i % 2 == 0) "JP" else "US", score = i * 100, ping = 300 - i * 10)
        } + server("7.7.7.7", "KR", 1_000_000, 1)
        val top = VpnGate.foreignFastest(list, 5)
        assertEquals(5, top.size)
        assertEquals("9.9.9.8", top[0].ip)
        assertEquals("9.9.9.7", top[1].ip)
        assertEquals("9.9.9.4", top[4].ip)
        assertTrue("한국 서버는 한 대도 없습니다", top.none { VpnGate.isKorea(it.country) })
    }

    @Test
    fun brokenConfigsAndEmptyListsAreSkipped() {
        val broken = server("3.3.3.3", "JP", 100, 50, config = "")
        assertTrue(VpnGate.foreignFastest(listOf(broken), 5).isEmpty())
        assertNull(VpnGate.fastestForeign(emptyList()))
        assertTrue(VpnGate.foreignFastest(emptyList(), 5).isEmpty())
    }
}

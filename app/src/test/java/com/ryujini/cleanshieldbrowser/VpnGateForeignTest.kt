package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.3.3: 유튜브 뮤직 우회용 **해외 서버 우선** 고르기 (v2.3.2 의 규칙을 새 점수로 이어 갑니다).
 *
 * 한국 IP 에서 `music.youtube.com` 이 막혀 해외 IP 가 필요합니다. 한국(KR) 서버는 후보에서
 * 빼고, 속도·지연·접속자 수를 합친 점수 순으로 고릅니다.
 */
class VpnGateForeignTest {

    private fun server(
        ip: String,
        country: String,
        ping: Int,
        speed: Long = 1_000_000L,
        sessions: Int = 1,
        config: String = "Y29uZmln"
    ) = VpnGate.Server(
        hostName = "host-" + ip,
        ip = ip,
        country = country,
        score = 0,
        pingMs = ping,
        speedBps = speed,
        sessions = sessions,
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
            server("1.1.1.1", "KR", 10),
            server("2.2.2.2", "JP", 80)
        )
        val top = VpnGate.foreignFastest(list, 5)
        assertEquals(1, top.size)
        assertEquals("2.2.2.2", top[0].ip)
        assertEquals("2.2.2.2", VpnGate.fastestForeign(list)?.ip)
    }

    @Test
    fun fastestFiveByScoreThenPing() {
        val list = (1..8).map { i ->
            server("9.9.9.$i", if (i % 2 == 0) "JP" else "US", ping = 300 - i * 10)
        } + server("7.7.7.7", "KR", 1)
        val top = VpnGate.foreignFastest(list, 5)
        assertEquals(5, top.size)
        assertEquals("9.9.9.8", top[0].ip)
        assertEquals("9.9.9.7", top[1].ip)
        assertEquals("9.9.9.4", top[4].ip)
        assertTrue("한국 서버는 한 대도 없습니다", top.none { VpnGate.isKorea(it.country) })
    }

    @Test
    fun crowdedForeignServerFallsBehind() {
        val list = listOf(
            server("1.1.1.1", "JP", 20, sessions = 400),
            server("2.2.2.2", "US", 35, sessions = 3)
        )
        assertEquals("2.2.2.2", VpnGate.fastestForeign(list)?.ip)
    }

    @Test
    fun brokenConfigsAndEmptyListsAreSkipped() {
        val broken = server("3.3.3.3", "JP", 50, config = "")
        assertTrue(VpnGate.foreignFastest(listOf(broken), 5).isEmpty())
        assertNull(VpnGate.fastestForeign(emptyList()))
        assertTrue(VpnGate.foreignFastest(emptyList(), 5).isEmpty())
    }
}

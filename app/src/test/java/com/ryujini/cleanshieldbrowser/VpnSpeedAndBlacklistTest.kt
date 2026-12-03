package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.3.3: 실제 속도 재기([VpnSpeedProbe])와 쿨다운 블랙리스트([VpnBlacklist]).
 *
 * VPNGate 목록의 숫자 대신 **실제로 받아 본 속도**로 느려짐을 판단하고, 방금 느려서 갈아탄
 * 서버는 10분 동안 다시 고르지 않습니다. 둘 다 순수 계산이라 기기 없이 고정합니다.
 */
class VpnSpeedAndBlacklistTest {

    // ------------------------------------------------------------ 실제 속도 재기

    @Test
    fun kbpsIsCountedFromBytesAndTime() {
        // 300KB 를 1초에 받았으면 2400 kbps.
        assertEquals(2400, VpnSpeedProbe.kbpsOf(300_000L, 1000L))
        // 0 이하 시간은 1ms 로 봅니다(0으로 나누지 않음).
        assertEquals(2_400_000, VpnSpeedProbe.kbpsOf(300_000L, 0L))
        assertEquals(0, VpnSpeedProbe.kbpsOf(0L, 500L))
    }

    @Test
    fun slowMeansLowSpeedOrHighLatency() {
        val fast = VpnSpeedProbe.Result(kbps = 5_000, latencyMs = 80, at = 0L)
        val slowSpeed = VpnSpeedProbe.Result(kbps = 200, latencyMs = 80, at = 0L)
        val slowPing = VpnSpeedProbe.Result(kbps = 5_000, latencyMs = 1_200, at = 0L)
        val unknownSpeed = VpnSpeedProbe.Result(kbps = 0, latencyMs = 90, at = 0L)
        assertFalse(VpnSpeedProbe.isSlow(fast))
        assertTrue(VpnSpeedProbe.isSlow(slowSpeed))
        assertTrue(VpnSpeedProbe.isSlow(slowPing))
        assertFalse("속도를 못 쟀으면 그것만으로 느리다고 하지 않습니다", VpnSpeedProbe.isSlow(unknownSpeed))
        assertFalse("잰 값이 없으면 느리다고 하지 않습니다", VpnSpeedProbe.isSlow(null))
    }

    @Test
    fun summaryIsReadable() {
        assertEquals(
            "4.2 Mbps · 120ms",
            VpnSpeedProbe.Result(kbps = 4_200, latencyMs = 120, at = 0L).summary
        )
        assertEquals(
            "350 kbps · -",
            VpnSpeedProbe.Result(kbps = 350, latencyMs = 0, at = 0L).summary
        )
        assertEquals("", VpnSpeedProbe.label(null))
    }

    // ------------------------------------------------------------ 블랙리스트

    @Test
    fun rememberedServerIsExcludedForTenMinutes() {
        val now = 1_000_000L
        val text = VpnBlacklist.remember("", "1.2.3.4", now)
        assertTrue(VpnBlacklist.blocked(text, now).contains("1.2.3.4"))
        assertTrue(VpnBlacklist.remember(context = null, ip = "x", now = now).isEmpty())
        // 10분이 지나면 다시 후보가 됩니다.
        assertTrue(
            VpnBlacklist.blocked(text, now + VpnBlacklist.FORGET_MS - 1).contains("1.2.3.4")
        )
        assertFalse(
            VpnBlacklist.blocked(text, now + VpnBlacklist.FORGET_MS).contains("1.2.3.4")
        )
    }

    @Test
    fun brokenTextIsIgnored() {
        val now = 5_000L
        assertTrue(VpnBlacklist.parse(null, now).isEmpty())
        assertTrue(VpnBlacklist.parse("", now).isEmpty())
        assertTrue(VpnBlacklist.parse("no-colon\n:123\n1.1.1.1:abc\n", now).isEmpty())
    }

    @Test
    fun severalServersKeepTheLaterDeadline() {
        val now = 1_000L
        var text = VpnBlacklist.remember("", "1.1.1.1", now)
        text = VpnBlacklist.remember(text, "1.1.1.1", now + 60_000L)
        val until = VpnBlacklist.parse(text, now)["1.1.1.1"]
        assertEquals(now + 60_000L + VpnBlacklist.FORGET_MS, until)
    }

    @Test
    fun encodeAndParseRoundTrip() {
        val map = linkedMapOf("1.1.1.1" to 9_000L, "2.2.2.2" to 8_000L)
        assertEquals(map, VpnBlacklist.parse(VpnBlacklist.encode(map), 1_000L))
    }
}

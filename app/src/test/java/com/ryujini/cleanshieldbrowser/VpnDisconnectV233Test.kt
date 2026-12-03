package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.3.3: VPN 을 끄면 열쇠 아이콘이 남고 폰 인터넷이 먹통 되던 문제의 수정이 소스에서
 * 되돌려지지 않았는지 확인합니다(사용자 제보 1순위).
 *
 * 실제 터널을 여는 일은 기기가 있어야 하지만, **끄는 순서**는 소스로 고정할 수 있습니다.
 *  - 앱이 다시 켜져 `connection` 이 null 이어도 기기에 VPN 이 남아 있으면 새로 바인드한 뒤 stop()
 *  - stop() 뒤 VPN 인터페이스가 내려갈 때까지 기다린 뒤에 정리
 *  - 끝까지 안 내려가면 "꺼짐" 이라고 적지 않고 실패로 알리며 기기 VPN 설정 길을 보여 줌
 */
class VpnDisconnectV233Test {

    private val main: File = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }

    private fun read(relative: String): String = File(main, relative).readText()

    private fun codeOnly(source: String): String {
        val kept = ArrayList<String>()
        var inBlock = false
        for (line in source.lines()) {
            val trimmed = line.trim()
            when {
                inBlock -> if (trimmed.contains("*/")) inBlock = false
                trimmed.startsWith("/*") -> if (!trimmed.contains("*/")) inBlock = true
                trimmed.startsWith("*") -> Unit
                trimmed.startsWith("//") -> Unit
                else -> kept.add(line)
            }
        }
        return kept.joinToString("\n")
    }

    private val tunnel: String by lazy { codeOnly(read("java/com/ryujini/cleanshieldbrowser/VpnTunnel.kt")) }
    private val activity: String by lazy { codeOnly(read("java/com/ryujini/cleanshieldbrowser/MainActivity.kt")) }

    @Test
    fun disconnectBindsAgainWhenTheConnectionWasLost() {
        assertTrue("끊을 때 붙어 있던 연결이 없으면 새로 바인드합니다", tunnel.contains("conn == null && (!down || serviceAlive(app))"))
        assertTrue("바인드한 연결로 stop() 을 보냅니다", tunnel.contains("conn?.stop()"))
    }

    @Test
    fun serviceCleanupWaitsForTheTunnelToGoDown() {
        val start = tunnel.indexOf("private fun runTeardown(")
        assertTrue(start >= 0)
        val body = tunnel.substring(start, minOf(tunnel.length, start + 2600))
        val stopAt = body.indexOf("conn?.stop()")
        val cleanupAt = body.indexOf("conn?.stopServiceIfNeed()")
        assertTrue("stop() 이 먼저입니다", stopAt >= 0)
        assertTrue("stopServiceIfNeed 는 stop() 뒤입니다", cleanupAt > stopAt)
        assertTrue("내려갈 때까지 기다리는 고리가 있습니다", body.contains("hostVpnUp(app) != true"))
        assertTrue("UI 스레드를 막지 않습니다", body.contains("Thread.sleep"))
    }

    @Test
    fun stuckTunnelIsNotReportedAsOff() {
        val start = tunnel.indexOf("private fun runTeardown(")
        val body = tunnel.substring(start, minOf(tunnel.length, start + 3000))
        assertTrue("남아 있으면 실패로 알립니다", body.contains("VpnPhase.ERROR"))
        assertTrue("이유를 남깁니다", body.contains("아직 기기에 남아 있어요"))
        assertFalse("남아 있는데 끄졌다고 적지 않습니다", body.contains("setPhase(app, VpnPhase.OFF)\n            } else"))
    }

    @Test
    fun vpnSheetOffersDeviceSettingsWhenStuck() {
        assertTrue("기기 VPN 설정으로 가는 단추", activity.contains("Settings.ACTION_VPN_SETTINGS"))
        assertTrue("터널이 남아 있을 때만 보입니다", activity.contains("hostVpnUp(this) == true"))
    }

    @Test
    fun vpnSheetNoLongerListsServers() {
        assertFalse("서버 목록 제목을 걷어 냈습니다", activity.contains("해외 서버 (빠른 순 5곳)"))
        assertFalse("서버 한 줄 목록도 없습니다", activity.contains("private fun serverRow("))
        assertTrue("대신 즉시 교체 단추", activity.contains("지금 더 빠른 서버로 교체"))
        assertTrue("실측 속도를 보여 줍니다", activity.contains("실측 속도"))
        assertTrue("접속자 수를 보여 줍니다", activity.contains("접속자 수"))
    }

    @Test
    fun watchLoopMeasuresSpeedAndKeepsABlacklist() {
        assertTrue("실측 속도를 잽니다", activity.contains("VpnSpeedProbe.measure("))
        assertTrue("느린 서버를 10분 뺍니다", activity.contains("VpnBlacklist.remember("))
        assertTrue("판단에 실측값을 넘깁니다", activity.contains("measured = vpnProbe"))
    }
}

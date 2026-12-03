package com.ryujini.cleanshieldbrowser

import com.tim.basevpn.state.ConnectionState
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 엔진 상태 → 화면 글자 (v2.3.1, 요구사항 4).
 *
 * v2.3.0 은 "켜짐 · 서버 넘김"이라는 기억값만 보여 줬습니다. 이제는 OpenVPN 3 엔진이 알려 준
 * 상태(CONNECTED / CONNECTING / DISCONNECTED …)를 그대로 옮기므로, 연결되지 않았는데
 * "연결됨"으로 보이는 일이 없습니다.
 */
class VpnStatusTextTest {

    @Test
    fun engineStatesMapToAppPhases() {
        assertEquals(VpnPhase.CONNECTED, VpnStatusText.phaseOf(ConnectionState.CONNECTED))
        assertEquals(VpnPhase.CONNECTING, VpnStatusText.phaseOf(ConnectionState.CONNECTING))
        assertEquals(VpnPhase.CONNECTING, VpnStatusText.phaseOf(ConnectionState.READYFORCONNECT))
        assertEquals(VpnPhase.CONNECTING, VpnStatusText.phaseOf(ConnectionState.IDLE))
        assertEquals(VpnPhase.DISCONNECTED, VpnStatusText.phaseOf(ConnectionState.DISCONNECTING))
        assertEquals(VpnPhase.DISCONNECTED, VpnStatusText.phaseOf(ConnectionState.DISCONNECTED))
        assertEquals(VpnPhase.ERROR, VpnStatusText.phaseOf(ConnectionState.PERMISSION_NOT_GRANTED))
    }

    @Test
    fun connectedShowsCountryAndServerAddress() {
        assertEquals(
            "연결됨 · JP · 219.100.37.198",
            VpnStatusText.label(VpnPhase.CONNECTED, "JP", "219.100.37.198")
        )
    }

    @Test
    fun connectedWithoutServerStillSaysConnected() {
        assertEquals("연결됨", VpnStatusText.label(VpnPhase.CONNECTED, null, null))
        assertEquals("연결됨", VpnStatusText.label(VpnPhase.CONNECTED, "  ", ""))
        assertEquals("연결됨 · 1.2.3.4", VpnStatusText.label(VpnPhase.CONNECTED, "", "1.2.3.4"))
    }

    @Test
    fun otherPhasesHaveShortHonestLabels() {
        assertEquals("꺼짐", VpnStatusText.label(VpnPhase.OFF, "JP", "1.1.1.1"))
        assertEquals("연결 중…", VpnStatusText.label(VpnPhase.CONNECTING, "JP", "1.1.1.1"))
        assertEquals("다시 연결 중…", VpnStatusText.label(VpnPhase.RECONNECTING, "JP", "1.1.1.1"))
        assertEquals("끊김", VpnStatusText.label(VpnPhase.DISCONNECTED, "JP", "1.1.1.1"))
        assertEquals("연결 실패", VpnStatusText.label(VpnPhase.ERROR, "JP", "1.1.1.1"))
    }
}

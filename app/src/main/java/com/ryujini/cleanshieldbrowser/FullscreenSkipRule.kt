package com.ryujini.cleanshieldbrowser

/**
 * 전체화면 `오프닝 건너뛰기` 단추를 띄울지 정하는 규칙 (v2.3.1, 요구사항 2).
 *
 * 두 갈래가 있습니다.
 *  1. **읽을 수 있는 페이지**(유튜브 등): 재생 중이고 재생 위치가 0~180초일 때만.
 *     3분을 넘긴 이어보기에서는 오프닝이 이미 지났으므로 띄우지 않습니다.
 *  2. **읽을 수 없는 페이지**(티비몬처럼 cross-origin iframe): 바깥 페이지에서 iframe 안의
 *     `<video>` 에 접근할 수 없어 재생 여부·위치를 모릅니다. 이때는 전체화면에 들어온 지
 *     [OPAQUE_DELAY_MS] 가 지나면 한 번 띄워 봅니다(한 세션 1회, 15초 표시).
 *
 * 순수 계산이라 기기 없이 단위 테스트로 고정합니다.
 */
object FullscreenSkipRule {

    /** 오프닝이라고 보는 재생 위치의 끝(초). 3분을 넘으면 이어보기로 봅니다. */
    const val OPENING_WINDOW_SECONDS = 180

    /** cross-origin 페이지에서 단추를 띄우기까지 기다리는 시간. */
    const val OPAQUE_DELAY_MS = 1200L

    /** 단추가 저절로 사라지기까지 보여 주는 시간. */
    const val SHOW_MS = 15000L

    /** 읽을 수 있는 페이지: 이 위치면 오프닝 구간입니다. */
    fun inOpeningWindow(positionSeconds: Int): Boolean =
        positionSeconds in 0..OPENING_WINDOW_SECONDS

    /**
     * 읽을 수 있는 페이지에서 단추를 띄워도 되는지.
     * 이미 한 번 쓴 세션이면(used) 다시 뜨지 않습니다.
     */
    fun shouldShowReadable(playing: Boolean, positionSeconds: Int, used: Boolean): Boolean =
        playing && !used && inOpeningWindow(positionSeconds)

    /**
     * 읽을 수 없는(cross-origin) 페이지에서 단추를 띄워도 되는지.
     * 이번 전체화면 세션에서 아직 보여 주지 않았고(used·seen·tried 모두 false),
     * 진입한 지 [OPAQUE_DELAY_MS] 가 지났을 때만.
     */
    fun shouldShowOpaque(elapsedMs: Long, used: Boolean, seen: Boolean, tried: Boolean): Boolean =
        !used && !seen && !tried && elapsedMs >= OPAQUE_DELAY_MS
}

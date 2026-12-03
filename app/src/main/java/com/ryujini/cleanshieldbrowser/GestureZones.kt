package com.ryujini.cleanshieldbrowser

/**
 * 전체화면에서 밝기·볼륨을 바꾸는 손짓 구역 (v2.2.3, 요구사항 1).
 *
 * v2.2.2 까지는 화면을 정확히 반으로 갈라(왼쪽 50% = 밝기, 오른쪽 50% = 볼륨) 손가락을
 * 위아래로 끌면 무조건 밝기·볼륨이 바뀌었습니다. 그래서 유튜브 설정 팝업이나 페이지 가운데를
 * 스크롤하려 해도 소리·밝기가 따라 움직였습니다.
 *
 * 이제는 양쪽 가장자리만 손짓을 받습니다. (v2.3.1: 30% → 20% 로 더 좁혔습니다)
 *  - 왼쪽 20%  (`x < width * 0.20`)  → 밝기
 *  - 오른쪽 20% (`x > width * 0.80`) → 볼륨
 *  - 가운데 60% (`0.20 ~ 0.80`)      → 아무 손짓도 잡지 않고, 터치·스크롤을 페이지(웹뷰)에
 *    그대로 넘깁니다. 유튜브 설정 팝업·목록 스크롤이 여기서 됩니다.
 *    (v2.3.1 사용자 요청: 30% 는 너무 넓어 페이지 조작이 자주 밝기·볼륨으로 먹혔습니다.)
 *
 * 웹 전체화면([MainActivity.FullscreenHolder])과 앱 안 재생 창([PlayerBox])이 같은 규칙을
 * 쓰도록 이 한 곳에 모았습니다. 순수 Kotlin 이라 단위 테스트로 확인합니다.
 */
object GestureZones {

    /** 왼쪽 밝기 구역의 끝 (화면 너비 비율). */
    const val LEFT_END = 0.20f

    /** 오른쪽 볼륨 구역의 시작 (화면 너비 비율). */
    const val RIGHT_START = 0.80f

    /** 가운데 구역 — 손짓 없음. */
    const val NONE = 0

    /** 왼쪽 가장자리 — 밝기. */
    const val BRIGHTNESS = 1

    /** 오른쪽 가장자리 — 볼륨. */
    const val VOLUME = 2

    /**
     * 손가락을 처음 누른 자리 [x] 가 화면 너비 [width] 에서 어느 구역인지 돌려줍니다.
     * 화면 너비를 아직 모르면(width <= 0) 손짓을 잡지 않습니다.
     */
    fun zoneFor(x: Float, width: Int): Int {
        if (width <= 0) return NONE
        if (!x.isFinite()) return NONE
        val w = width.toFloat()
        return when {
            x < w * LEFT_END -> BRIGHTNESS
            x > w * RIGHT_START -> VOLUME
            else -> NONE
        }
    }

    /** 이 구역이 밝기·볼륨 손짓인지 (가운데 60% 는 false). */
    fun isAdjust(zone: Int): Boolean = zone == BRIGHTNESS || zone == VOLUME

    /** 설정 안내에 쓰는 한 줄. */
    fun summary(): String = "왼쪽 20% = 밝기 · 오른쪽 20% = 볼륨 · 가운데 60% = 페이지 스크롤"
}

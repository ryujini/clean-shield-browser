package com.ryujini.cleanshieldbrowser

/**
 * 가로로 보다가 세로로 돌리면 웹 전체화면에서 빠져나오게 하는 규칙 (v2.1.9).
 *
 * 화면 방향 센서는 값이 바뀔 때만 알려 주므로, 세로가 된 뒤 **0.5초 동안 그대로**일 때만
 * 빠져나옵니다(자세를 바꾸는 도중 지나가는 값으로 튕기지 않게).
 *
 * 처음부터 세로로 켠 영상은 여기서 걸리지 않습니다 — **가로를 한 번이라도 본 뒤**에만
 * 세로 전환을 "돌아가기"로 봅니다.
 *
 * v2.1.8 에서 [com.ryujini.cleanshieldbrowser.FocusRecording] 과 함께 들어왔던 규칙을,
 * v2.1.7 로 되돌린 뒤에도 이 기능만은 남기도록 따로 옮겨 담았습니다.
 */
class FullscreenRotationGuard {

    enum class Action {
        /** 아무 일도 하지 않습니다. */
        NONE,

        /** 0.5초 뒤에 [confirm] 으로 한 번 더 확인해 볼 것을 청합니다. */
        SCHEDULE_EXIT,

        /** 세로에서 다시 가로로 돌아왔으니, 예약해 둔 확인을 취소합니다. */
        CANCEL_EXIT
    }

    private var active = false

    /** 이번 전체화면에서 가로 화면을 한 번이라도 봤는지. */
    private var sawLandscape = false

    /** 세로 전환 확인을 기다리는 중인지. */
    private var settling = false

    fun start() {
        active = true
        sawLandscape = false
        settling = false
    }

    fun stop() {
        active = false
        sawLandscape = false
        settling = false
    }

    val isActive: Boolean
        get() = active

    /** 방향 센서 값(0~359)이 바뀔 때마다 부릅니다. */
    fun onOrientation(degrees: Int): Action {
        if (!active) return Action.NONE
        // ORIENTATION_UNKNOWN(-1) 처럼 알 수 없는 값은 무시합니다.
        if (degrees < 0) return Action.NONE
        val landscape = isLandscape(degrees)
        val portrait = isPortrait(degrees)
        if (!landscape && !portrait) return Action.NONE
        if (landscape) {
            val wasSettling = settling
            sawLandscape = true
            settling = false
            return if (wasSettling) Action.CANCEL_EXIT else Action.NONE
        }
        if (!sawLandscape || settling) return Action.NONE
        settling = true
        return Action.SCHEDULE_EXIT
    }

    /**
     * 0.5초 뒤에 부릅니다. 그때도 세로라면(그리고 가로에서 넘어온 상태라면) true —
     * 전체화면을 빠져나올 때입니다.
     */
    fun confirm(degrees: Int): Boolean {
        if (!active) return false
        val exit = sawLandscape && isPortrait(degrees)
        if (exit) sawLandscape = false
        settling = false
        return exit
    }

    companion object {
        fun isLandscape(degrees: Int): Boolean {
            val d = ((degrees % 360) + 360) % 360
            return d in 45..134 || d in 225..314
        }

        fun isPortrait(degrees: Int): Boolean {
            val d = ((degrees % 360) + 360) % 360
            return d in 0..44 || d in 136..224 || d in 315..359
        }
    }
}

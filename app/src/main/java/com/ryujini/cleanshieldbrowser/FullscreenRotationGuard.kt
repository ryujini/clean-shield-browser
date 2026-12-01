package com.ryujini.cleanshieldbrowser

/**
 * 가로로 보다가 세로로 돌리면 웹 전체화면에서 빠져나오게 하는 규칙 (v2.1.9 → v2.2.2).
 *
 * 화면 방향 센서는 값이 바뀔 때만 알려 주므로, 세로가 된 뒤 **1.0초 동안 그대로**일 때만
 * 빠져나옵니다(자세를 바꾸는 도중 지나가는 값으로 튕기지 않게).
 *
 * 처음부터 세로로 켠 영상은 여기서 걸리지 않습니다 — **가로를 한 번이라도 본 뒤**에만
 * 세로 전환을 "돌아가기"로 봅니다.
 *
 * v2.2.2 (요구사항 4): 가로(`60..120`, `240..300`)와 **정립 세로**(`0..25`, `335..359`)
 * 사이에 **데드존**을 두었습니다. v2.1.9 까지는 `45..134`·`0..44` 처럼 넓게 잡아,
 * 폰을 조금만 기울여도(예: 30도, 50도) 세로·가로로 단정해 흔들림 오인식이 생겼습니다.
 * 거꾸로 든 세로(180도 언저리)도 이제 "세로"로 보지 않습니다(데드존).
 */
class FullscreenRotationGuard {

    enum class Action {
        /** 아무 일도 하지 않습니다. */
        NONE,

        /** [CONFIRM_DELAY_MS] 뒤에 [confirm] 으로 한 번 더 확인해 볼 것을 청합니다. */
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
        // ORIENTATION_UNKNOWN(-1) 처럼 알 수 없는 값과 데드존은 무시합니다.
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
     * [CONFIRM_DELAY_MS] 뒤에 부릅니다. 그때도 세로라면(그리고 가로에서 넘어온 상태라면) true —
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
        /** v2.2.2 (요구사항 4): 세로가 된 뒤 이만큼 그대로여야 돌아갑니다(0.5초 → 1.0초). */
        const val CONFIRM_DELAY_MS = 1000L

        /** v2.2.2 (요구사항 4): 누워 있는 가로 (오른쪽으로 눕힘 60~120, 왼쪽으로 눕힘 240~300). */
        fun isLandscape(degrees: Int): Boolean {
            val d = normalize(degrees)
            return d in 60..120 || d in 240..300
        }

        /** v2.2.2 (요구사항 4): 똑바로 든 세로 (0~25, 335~359). 거꾸로 든 세로는 넣지 않습니다. */
        fun isPortrait(degrees: Int): Boolean {
            val d = normalize(degrees)
            return d in 0..25 || d in 335..359
        }

        /** 가로도 세로도 아닌 사이값(데드존). 폰을 들고 자세를 바꾸는 도중의 값입니다. */
        fun isDeadZone(degrees: Int): Boolean {
            val d = normalize(degrees)
            return !isLandscape(d) && !isPortrait(d)
        }

        fun normalize(degrees: Int): Int = ((degrees % 360) + 360) % 360
    }
}

/**
 * 세로로 보다가 **가로로 돌렸을 때** 재생 중인 영상을 자동으로 전체화면에 넣자는 규칙
 * (v2.2.2, 요구사항 5).
 *
 * 세로 → 가로 한 번만 봅니다. 정립 세로(`0..25`, `335..359`)에서 출발해 가로(`60..120`,
 * `240..300`)가 되고 **1.0초 동안 가로 그대로**일 때만 청합니다(데드존은 무시).
 * 다시 세로로 돌아오면 예약을 취소합니다.
 */
class RotateToFullscreenGuard {

    enum class Action {
        NONE,

        /** [FullscreenRotationGuard.CONFIRM_DELAY_MS] 뒤에 [confirm] 으로 확인할 것을 청합니다. */
        SCHEDULE_ENTER,

        /** 다시 세로로 돌아왔으니 예약을 취소합니다. */
        CANCEL_ENTER
    }

    private var active = false

    /** 정립 세로를 봤는지 (이미 가로에서 시작한 경우에는 걸리지 않게). */
    private var sawPortrait = false

    private var settling = false

    fun start() {
        active = true
        sawPortrait = false
        settling = false
    }

    fun stop() {
        active = false
        sawPortrait = false
        settling = false
    }

    val isActive: Boolean
        get() = active

    fun onOrientation(degrees: Int): Action {
        if (!active) return Action.NONE
        if (degrees < 0) return Action.NONE
        if (FullscreenRotationGuard.isDeadZone(degrees)) return Action.NONE
        if (FullscreenRotationGuard.isPortrait(degrees)) {
            val wasSettling = settling
            sawPortrait = true
            settling = false
            return if (wasSettling) Action.CANCEL_ENTER else Action.NONE
        }
        // 가로
        if (!sawPortrait || settling) return Action.NONE
        settling = true
        return Action.SCHEDULE_ENTER
    }

    /** [FullscreenRotationGuard.CONFIRM_DELAY_MS] 뒤에 부릅니다. 그때도 가로면 true. */
    fun confirm(degrees: Int): Boolean {
        if (!active) return false
        val enter = sawPortrait && FullscreenRotationGuard.isLandscape(degrees)
        if (enter) sawPortrait = false
        settling = false
        return enter
    }
}

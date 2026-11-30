package com.ryujini.cleanshieldbrowser

/**
 * 열려 있는 팝업창들을 한 곳에 모아 두는 그릇 (v2.1.8, 요구사항 1).
 *
 * v2.1.7 까지는 `🛡 설정`·`영상 다운로드` 창의 `📁 다운로드 목록 열기` 가 목록 창만 띄우고
 * 자기 창을 닫지 않아, 목록 창이 부모 창 **위에** 겹쳐 남았습니다. 영상을 열어 재생 창을
 * 닫으면 뒤에 목록 창이, 그 뒤에 설정 창이 다시 나타나 "팝업이 안 닫힌다"는 문제가 됐습니다.
 *
 * 이제 앱이 여는 **모든 모달 창**이 열릴 때 자기 이름표와 함께 닫는 방법을 여기에 적어 두고,
 * 화면을 크게 바꾸는 순간(목록 열기·영상 열기·폰 영상 고르기 등)에 [closeAll] 로 **한 번에
 * 전부** 닫습니다. 창이 스스로 닫히면 [forget] 으로 이름표를 지웁니다.
 */
class ModalStack {

    private val open = LinkedHashMap<String, () -> Unit>()

    /** 창 하나를 등록합니다(이미 같은 이름표가 있으면 새것으로 바꿉니다). */
    fun register(tag: String, close: () -> Unit) {
        open[tag] = close
    }

    /** 창이 스스로 닫혔을 때 이름표를 지웁니다. */
    fun forget(tag: String) {
        open.remove(tag)
    }

    fun isOpen(tag: String): Boolean = open.containsKey(tag)

    fun count(): Int = open.size

    /** 등록된 이름표들(테스트·디버그용). */
    fun tags(): List<String> = open.keys.toList()

    /**
     * 열려 있는 창을 **모두** 닫고 닫은 개수를 돌려줍니다.
     * 하나를 닫다가 예외가 나도 나머지를 계속 닫습니다.
     */
    fun closeAll(): Int {
        if (open.isEmpty()) return 0
        val closing = ArrayList<Pair<String, () -> Unit>>(open.size)
        for ((tag, close) in open) closing.add(tag to close)
        // 닫히는 도중 새로 열리는 창이 섞이지 않게 목록을 먼저 비웁니다.
        open.clear()
        for ((_, close) in closing) {
            try {
                close()
            } catch (t: Throwable) {
            }
        }
        return closing.size
    }
}

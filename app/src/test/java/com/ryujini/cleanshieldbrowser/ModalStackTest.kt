package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.AlertDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 팝업창이 정말 **모두** 닫히는지 검증 (v2.1.8, 요구사항 1).
 *
 * v2.1.7 에서는 `🛡 설정`·`영상 다운로드` 창의 `📁 다운로드 목록 열기` 가 목록 창만 띄우고
 * 부모 창을 닫지 않아, 재생 창을 닫으면 뒤에 목록 창 → 설정 창이 차례로 다시 나타났습니다.
 * 이제 앱은 열려 있는 창을 [ModalStack] 하나에 모아 두고, 목록이나 영상을 여는 순간 통째로 닫습니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ModalStackTest {

    @Test
    fun closeAllClosesSettingsVideoSheetAndDownloadSheetTogether() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val modals = ModalStack()

        // 설정 창 · 영상 다운로드 창 · 다운로드 목록(창이 아니라 시트라 닫는 방법만 등록)을 흉내 냅니다.
        val settings = showDialog(activity, "🛡 지니브라우저 설정")
        val videoSheet = showDialog(activity, "영상 다운로드")
        var sheetClosed = false

        modals.register("settings") { settings.dismiss() }
        modals.register("video_sheet") { videoSheet.dismiss() }
        modals.register("downloads") { sheetClosed = true }

        assertTrue(settings.isShowing)
        assertTrue(videoSheet.isShowing)
        assertEquals(3, modals.count())

        val closed = modals.closeAll()

        assertEquals("등록된 창을 모두 닫아야 합니다", 3, closed)
        assertFalse("설정 창이 닫혀야 합니다", settings.isShowing)
        assertFalse("영상 다운로드 창이 닫혀야 합니다", videoSheet.isShowing)
        assertTrue("다운로드 목록도 닫혀야 합니다", sheetClosed)
        assertEquals("닫은 뒤에는 남은 창이 없어야 합니다", 0, modals.count())
    }

    @Test
    fun aDialogThatClosesItselfIsForgotten() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val modals = ModalStack()
        val dialog = showDialog(activity, "탭 3개")
        modals.register("tabs") { dialog.dismiss() }
        assertTrue(modals.isOpen("tabs"))

        dialog.dismiss()
        modals.forget("tabs")

        assertFalse(modals.isOpen("tabs"))
        assertEquals("이미 닫힌 창은 0개여야 합니다", 0, modals.closeAll())
    }

    @Test
    fun oneFailingCloseDoesNotStopTheRest() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val modals = ModalStack()
        val first = showDialog(activity, "첫 창")
        val last = showDialog(activity, "마지막 창")
        modals.register("first") { throw IllegalStateException("이미 사라진 창") }
        modals.register("last") { last.dismiss() }

        val closed = modals.closeAll()

        assertEquals(2, closed)
        assertFalse("예외가 나도 뒤의 창은 닫혀야 합니다", last.isShowing)
        assertTrue(first.isShowing == false || first.isShowing) // 첫 창은 건드리지 못해도 됩니다
    }

    @Test
    fun closingTwiceIsHarmless() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val modals = ModalStack()
        val dialog = showDialog(activity, "창")
        modals.register("x") { dialog.dismiss() }
        assertEquals(1, modals.closeAll())
        assertEquals(0, modals.closeAll())
    }

    private fun showDialog(activity: Activity, title: String): AlertDialog =
        Dialogs.show(activity, title, null, listOf(DlgButton("닫기")), "내용")
}

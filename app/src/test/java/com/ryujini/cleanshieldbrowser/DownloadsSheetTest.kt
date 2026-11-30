package com.ryujini.cleanshieldbrowser

import android.app.Activity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 📱 폰 영상을 고를 때 다운로드 탐색기가 확실히 닫히는지 검증 (v2.1.7, 요구사항 4).
 *
 * v2.1.6 까지는 파일 선택기를 먼저 띄우고 돌아온 뒤에야 목록 창을 닫아서, 재생을 마치고
 * 돌아왔을 때 뒤에 목록 창이 남는 경우가 있었습니다. 이제는 **선택기를 열기 전에** 닫습니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DownloadsSheetTest {

    @Test
    fun pickingPhoneVideoClosesTheSheetBeforeOpeningThePicker() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        var sheet: DownloadsSheet? = null
        var picks = 0
        var closed = 0
        var showingWhenPickerOpened = true

        val built = DownloadsSheet(
            activity = activity,
            onPickPhoneVideo = {
                picks++
                // 파일 선택기를 여는 순간에는 목록 창이 이미 닫혀 있어야 합니다.
                showingWhenPickerOpened = sheet?.isShowing ?: false
            }
        )
        built.onClosed = { closed++ }
        sheet = built

        built.show()
        assertTrue("다운로드 탐색기가 열리지 않았습니다", built.isShowing)

        built.pickPhoneVideo()

        assertEquals("📱 폰 영상 선택기가 한 번 열려야 합니다", 1, picks)
        assertFalse(
            "파일 선택기를 열기 전에 목록 창이 닫혀 있어야 합니다",
            showingWhenPickerOpened
        )
        assertFalse("목록 창이 닫혀 있어야 합니다", built.isShowing)
        assertEquals("앱에 닫힘을 한 번 알려야 합니다", 1, closed)

        // 한 번 더 닫아도 앱에 두 번 알리지 않습니다(뒤에 창이 다시 뜨는 원인이 됩니다).
        built.dismiss()
        assertEquals(1, closed)
    }

    @Test
    fun dismissingClosesTheDialogAndNotifiesOnce() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        var closed = 0
        val sheet = DownloadsSheet(activity)
        sheet.onClosed = { closed++ }
        sheet.show()
        assertTrue(sheet.isShowing)
        sheet.dismiss()
        assertFalse(sheet.isShowing)
        sheet.dismiss()
        assertEquals(1, closed)
    }

    @Test
    fun phoneVideoChipDoesNothingWhenThereIsNoPicker() {
        // 📱 단추가 없는 화면(다른 곳에서 연 목록)에서는 아무 일도 일어나지 않아야 합니다.
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val sheet = DownloadsSheet(activity)
        sheet.show()
        sheet.pickPhoneVideo()
        assertTrue("고르는 기능이 없으면 창은 그대로여야 합니다", sheet.isShowing)
    }
}

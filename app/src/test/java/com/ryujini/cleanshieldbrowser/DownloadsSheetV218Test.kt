package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.Dialog
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File

/**
 * 다운로드 탐색기의 v2.1.8 변화 검증 (요구사항 3·2·5).
 *
 *  1. `🕒` 아이콘만 있던 단추가 `🕒 최근영상` 이 되었는지
 *  2. 앱 보관함 파일을 길게 누르면 `📤 폰으로 내보내기` 가 나오는지
 *  3. 일반 보관함에 `🔴 Recording` 폴더가 보이고, 들어가면 녹화 파일이 보이는지
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DownloadsSheetV218Test {

    private lateinit var activity: Activity

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        PrivateStore.root(activity).listFiles()?.forEach { it.deleteRecursively() }
        PrivateStore.recordingDir(activity).listFiles()?.forEach { it.delete() }
    }

    @After
    fun tearDown() {
        PrivateStore.root(activity).listFiles()?.forEach { it.deleteRecursively() }
        PrivateStore.recordingDir(activity).listFiles()?.forEach { it.delete() }
    }

    @Test
    fun theRecentVideoChipNowCarriesItsName() {
        val sheet = DownloadsSheet(activity)
        sheet.show()

        val texts = allTexts(dialogOf(sheet))
        assertTrue("🕒 최근영상 단추가 있어야 합니다: " + texts, texts.contains("🕒 최근영상"))
        assertFalse("아이콘만 있는 예전 단추는 없어야 합니다", texts.contains("🕒"))
    }

    @Test
    fun aPrivateFileOffersTheExportToPhoneAction() {
        File(PrivateStore.root(activity), "받은 영상.mp4").writeText("영상")
        val sheet = DownloadsSheet(activity)
        sheet.show()

        openMenuOf(sheet, "받은 영상.mp4")

        val menuTexts = allTexts(ShadowDialog.getLatestDialog())
        assertTrue("보관함 파일은 폰으로 내보낼 수 있어야 합니다: " + menuTexts, menuTexts.any { it.contains("폰으로 내보내기") })
    }

    @Test
    fun theGeneralVaultShowsTheRecordingFolderAndItsFiles() {
        PrivateStore.newRecordingFile(activity).writeText("녹화")

        val sheet = DownloadsSheet(activity)
        sheet.show()
        val root = allTexts(dialogOf(sheet))
        assertTrue("🔴 Recording 폴더가 보여야 합니다: " + root, root.contains("🔴 Recording"))

        // 폴더를 누르면 녹화 파일이 보입니다.
        clickText(dialogOf(sheet), "🔴 Recording")
        val inside = allTexts(dialogOf(sheet))
        assertTrue("녹화 파일이 보여야 합니다: " + inside, inside.any { it.startsWith("지니녹화_") })
        assertTrue("화면 녹화 표시가 붙어야 합니다: " + inside, inside.any { it.contains("🔴 화면 녹화") })
    }

    // ------------------------------------------------------------- 도우미

    private fun dialogOf(sheet: DownloadsSheet): Dialog? = ShadowDialog.getLatestDialog()

    private fun openMenuOf(sheet: DownloadsSheet, fileName: String) {
        val dialog = ShadowDialog.getLatestDialog() ?: return
        val label = findText(dialog.window?.decorView, fileName) ?: return
        var current: View? = label
        while (current != null) {
            if (current.hasOnLongClickListeners()) {
                current.performLongClick()
                return
            }
            current = current.parent as? View
        }
    }

    private fun clickText(dialog: Dialog?, text: String) {
        val view = findText(dialog?.window?.decorView, text) ?: return
        var current: View? = view
        while (current != null && !current.isClickable) {
            current = current.parent as? View
        }
        current?.performClick()
    }

    private fun allTexts(dialog: Dialog?): List<String> {
        val out = ArrayList<String>()
        collect(dialog?.window?.decorView, out)
        return out
    }

    private fun findText(root: View?, text: String): TextView? {
        if (root == null) return null
        if (root is TextView && root.text?.toString() == text) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findText(root.getChildAt(i), text)?.let { return it }
            }
        }
        return null
    }

    private fun collect(root: View?, out: MutableList<String>) {
        if (root == null) return
        if (root is TextView) {
            val value = root.text?.toString().orEmpty()
            if (value.isNotBlank()) {
                out.add(value)
                // "🔴 화면 녹화" 처럼 한 줄 안에 덧붙은 설명도 따로 찾을 수 있게 나눠 담습니다.
                for (part in value.split(" · ")) {
                    if (part.isNotBlank() && part != value) out.add(part)
                }
            }
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) collect(root.getChildAt(i), out)
        }
    }
}

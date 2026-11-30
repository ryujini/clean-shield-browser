package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 받은 파일·화면 녹화가 **앱 비공개 보관함**에 저장되는지 검증 (v2.1.8, 요구사항 2·5).
 *
 * v2.1.7 까지는 공용 `Download/` 폴더(MediaStore.Downloads)에 저장해서 삼성 갤러리·내 파일에
 * 그대로 보였습니다. 이제는 `filesDir/archive` 와 그 안의 `Recording` 폴더에 넣어 다른 앱이
 * 볼 수 없게 하고, 사용자가 원할 때만 `📤 폰으로 내보내기` 로 공용 폴더에 사본을 냅니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PrivateStoreTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // 앞선 테스트가 남긴 파일을 지웁니다.
        PrivateStore.root(context).listFiles()?.forEach { it.deleteRecursively() }
        PrivateStore.recordingDir(context).listFiles()?.forEach { it.delete() }
    }

    @Test
    fun receivedFilesLandInsideTheAppPrivateFolder() {
        val root = PrivateStore.root(context)

        assertTrue(
            "보관함은 앱 전용 filesDir 안이어야 합니다",
            root.absolutePath.startsWith(context.filesDir.absolutePath)
        )

        val tmp = File(context.cacheDir, "incoming.mp4").apply { writeText("영상") }
        val saved = PrivateStore.importFile(context, tmp, "드라마 1화.mp4")

        assertEquals("드라마 1화.mp4", saved)
        assertTrue("파일이 보관함에 있어야 합니다", File(root, "드라마 1화.mp4").exists())
        assertFalse("임시 파일은 옮겨져야 합니다", tmp.exists())
        assertTrue(
            "갤러리·내 파일이 보는 공용 Download 폴더에는 없어야 합니다",
            publicDownloads().listFiles().isNullOrEmpty() ||
                publicDownloads().listFiles()!!.none { it.name == "드라마 1화.mp4" }
        )
        assertEquals(1, PrivateStore.listReceived(context).size)
    }

    @Test
    fun recordingsGoIntoTheRecordingFolderAndAreSeenInTheList() {
        val name = PrivateStore.recordingName(1000L)
        assertTrue("녹화 이름은 지니녹화_… .mp4 여야 합니다: " + name, Regex("^지니녹화_\\d{8}_\\d{6}\\.mp4$").matches(name))

        val file = PrivateStore.newRecordingFile(context)
        file.writeText("녹화")

        val recordings = PrivateStore.listRecordings(context)
        assertEquals(1, recordings.size)
        assertTrue(recordings[0].recording)
        assertEquals(PrivateStore.recordingDir(context), recordings[0].file.parentFile)
        assertTrue(
            "녹화 파일도 앱 전용 폴더 안이어야 합니다",
            recordings[0].file.absolutePath.startsWith(context.filesDir.absolutePath)
        )
        // 받은 파일 목록(다운로드 탐색기)에는 녹화가 섞이지 않습니다 — 🔴 Recording 폴더에서 봅니다.
        assertEquals(0, PrivateStore.listReceived(context).size)
    }

    @Test
    fun sameNameGetsANumberInsteadOfOverwriting() {
        val dir = PrivateStore.root(context)
        assertEquals("a.mp4", PrivateStore.uniqueName(dir, "a.mp4"))
        File(dir, "a.mp4").writeText("1")
        assertEquals("a (2).mp4", PrivateStore.uniqueName(dir, "a.mp4"))
        File(dir, "a (2).mp4").writeText("2")
        assertEquals("a (3).mp4", PrivateStore.uniqueName(dir, "a.mp4"))
    }

    @Test
    fun fileNamesCannotEscapeTheFolder() {
        assertEquals("a_b.mp4", PrivateStore.cleanFileName("a/b.mp4"))
        val cleaned = PrivateStore.cleanFileName("../../evil.mp4")
        assertFalse("폴더 밖으로 나가는 이름이면 안 됩니다", cleaned.contains("/"))
        assertFalse(cleaned.contains("\\"))
        assertEquals("이름이 비면 대신 채워 넣습니다", true, PrivateStore.cleanFileName("  ").isNotBlank())
    }

    @Test
    fun exportingOneFilePutsACopyOnThePhoneButKeepsTheOriginal() {
        val file = File(PrivateStore.root(context), "내보낼 영상.mp4").apply { writeText("영상 내용") }
        val item = PrivateStore.listReceived(context).first { it.name == "내보낼 영상.mp4" }

        val uri: Uri? = PrivateStore.exportToPhone(context, item)

        assertNotNull("내보내기가 되어야 합니다", uri)
        // 기기에 따라 MediaStore 로 들어가거나(읽어서 확인) 공용 폴더에 직접 복사됩니다.
        val copied = try {
            context.contentResolver.openInputStream(uri!!)?.use { it.readBytes() }
        } catch (t: Throwable) {
            null
        }
        val exported = File(publicDownloads(), "내보낼 영상.mp4")
        if (copied != null) {
            assertEquals("내보낸 내용이 같아야 합니다", "영상 내용", String(copied))
        } else {
            assertTrue("공용 Download/CleanShield 에 사본이 있어야 합니다", exported.exists())
        }
        assertTrue("보관함의 원본은 그대로여야 합니다", file.exists())
    }

    @Test
    fun theDownloadListShowsPrivateFilesWithTheExportMark() {
        File(PrivateStore.root(context), "받은 영상.mp4").writeText("영상")

        val listed = DownloadsStore.list(context).filter { it.name == "받은 영상.mp4" }

        assertEquals(1, listed.size)
        assertTrue("앱 보관함 파일로 표시되어야 합니다", listed[0].private)
        assertFalse("녹화 파일은 아닙니다", listed[0].recording)
    }

    @Test
    fun deletingAndRenamingWorkInsideTheArchive() {
        File(PrivateStore.root(context), "old.mp4").writeText("x")
        val item = PrivateStore.listReceived(context).first { it.name == "old.mp4" }

        val renamed = PrivateStore.rename(context, item, "new.mp4")
        assertEquals("new.mp4", renamed)
        assertFalse(File(PrivateStore.root(context), "old.mp4").exists())

        val renamedItem = PrivateStore.listReceived(context).first { it.name == "new.mp4" }
        assertTrue(PrivateStore.delete(renamedItem))
        assertNull(PrivateStore.listReceived(context).firstOrNull { it.name == "new.mp4" })
    }

    private fun publicDownloads(): File {
        val folder = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "CleanShield"
        )
        if (!folder.exists()) folder.mkdirs()
        return folder
    }
}

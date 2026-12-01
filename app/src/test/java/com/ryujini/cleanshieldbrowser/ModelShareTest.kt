package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.content.pm.ProviderInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileNotFoundException

/**
 * 지니 앱끼리 모델을 나눠 주는 통로 검증 (v2.2.2, 요구사항 0).
 *
 * 이 앱도 모델 공급원이 되어, 같은 서명 키로 서명된 지니 앱에게만 자기 모델 폴더를 열어 줍니다.
 * 목록·읽기·MIME·폴더 밖 접근 차단을 확인합니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ModelShareTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun provider(): ModelShareProvider {
        val provider = ModelShareProvider()
        val info = ProviderInfo().apply {
            authority = ModelShareProvider.AUTHORITY
            exported = true
            grantUriPermissions = false
        }
        provider.attachInfo(context, info)
        return provider
    }

    private fun modelFile(name: String, size: Int): File {
        val dir = ModelShareProvider.modelDir(context)
        val file = File(dir, name)
        file.writeBytes(ByteArray(size) { (it % 100).toByte() })
        return file
    }

    @Test
    fun modelsInTheFolderAreListedAndNothingElseIs() {
        modelFile("tiny.gguf", 32)
        File(ModelShareProvider.modelDir(context), "notes.txt").writeText("not a model")
        val provider = provider()

        val cursor = provider.query(ModelShareProvider.modelsUri(), null, null, null, null)
        assertNotNull(cursor)
        cursor!!
        assertEquals("모델 하나만 목록에 올라야 합니다", 1, cursor.count)
        cursor.moveToFirst()
        assertEquals("tiny.gguf", cursor.getString(cursor.getColumnIndexOrThrow(ModelShareProvider.COLUMN_NAME)))
        assertEquals(32L, cursor.getLong(cursor.getColumnIndexOrThrow(ModelShareProvider.COLUMN_SIZE)))
    }

    @Test
    fun anEmptyFolderListsNothing() {
        val provider = provider()
        val cursor = provider.query(ModelShareProvider.modelsUri(), null, null, null, null)
        assertEquals(0, cursor!!.count)
    }

    @Test
    fun aModelFileCanBeReadAsItIs() {
        modelFile("tiny.gguf", 16)
        val provider = provider()
        val uri = ModelShareProvider.modelUri("tiny.gguf")
        val descriptor = provider.openFile(uri, "r")
        val bytes = descriptor.use { java.io.FileInputStream(it.fileDescriptor).readBytes() }
        assertEquals(16, bytes.size)
    }

    @Test
    fun aNameThatEscapesTheFolderIsRefused() {
        val provider = provider()
        var refused = false
        try {
            provider.openFile(ModelShareProvider.modelUri(".."), "r")
        } catch (t: FileNotFoundException) {
            refused = true
        }
        assertTrue("폴더 밖 이름은 거절해야 합니다", refused)
    }

    @Test
    fun filesNotInTheModelListAreNotServedEvenIfPresent() {
        File(ModelShareProvider.modelDir(context), "private.txt").writeText("비밀")
        val provider = provider()
        var refused = false
        try {
            provider.openFile(ModelShareProvider.modelUri("private.txt"), "r")
        } catch (t: FileNotFoundException) {
            refused = true
        }
        assertTrue("목록에 없는 파일은 내주면 안 됩니다", refused)
    }

    @Test
    fun mimeTypesAndUris() {
        assertEquals("application/octet-stream", ModelShareProvider.mimeOf("a.gguf"))
        assertEquals("application/x-tflite-task", ModelShareProvider.mimeOf("b.task"))
        assertEquals("application/octet-stream", ModelShareProvider.mimeOf("noext"))
        assertEquals(
            "content://com.ryujini.cleanshieldbrowser.modelshare/models",
            ModelShareProvider.modelsUri().toString()
        )
        assertEquals(
            "content://com.ryujini.cleanshieldbrowser.modelshare/model/tiny.gguf",
            ModelShareProvider.modelUri("tiny.gguf").toString()
        )
        val provider = provider()
        assertEquals("vnd.android.cursor.dir/vnd.ryujini.model", provider.getType(ModelShareProvider.modelsUri()))
        assertEquals("application/octet-stream", provider.getType(ModelShareProvider.modelUri("tiny.gguf")))
    }

    @Test
    fun theJiniAppsAreTheKnownPeersIncludingJiniMemo() {
        // v2.2.3 (요구사항 3): 지니메모가 목록에 들어와 여섯 주소가 되었습니다(지니메모는 두 주소).
        val peers = ModelShareProvider.peerAuthorities()
        assertEquals(6, peers.size)
        assertTrue(peers.contains("com.ryujini.cleanshieldbrowser.modelshare"))
        assertTrue(peers.contains("com.ryujini.jinijanggi.modelshare"))
        assertTrue(peers.contains("com.ryujini.jakolivesubtitle.modelshare"))
        assertTrue(peers.contains("com.ryujini.jiniphoto.modelshare"))
        assertTrue(peers.contains("com.jinisoft.jinimemo.modelshare"))
        assertTrue(peers.contains("com.ryujini.jinimemo.modelshare"))
    }

    @Test
    fun theRoomIsReadOnlyForPeers() {
        val provider = provider()
        var refused = 0
        for (call in listOf<() -> Unit>(
            { provider.insert(ModelShareProvider.modelsUri(), null) },
            { provider.delete(ModelShareProvider.modelsUri(), null, null) },
            { provider.update(ModelShareProvider.modelsUri(), null, null, null) }
        )) {
            try {
                call()
            } catch (t: UnsupportedOperationException) {
                refused++
            }
        }
        assertEquals("모델 통로는 읽기만 됩니다", 3, refused)
    }
}

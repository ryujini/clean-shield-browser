package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

/**
 * 온디바이스 모델(Qwen2.5-1.5B) 내려받기·복사·공유 약속 검증 (v2.2.3, 요구사항 3).
 *
 * - 다섯 지니 앱이 같은 파일 이름과 주소를 씁니다(지니메모의 `ModelDownloader` 와 같은 모델).
 * - 화면이 꺼져도 받는 일이 이어지도록 `dataSync` 전경 서비스가 매니페스트에 있습니다.
 * - 지니메모의 두 공유 주소(`com.jinisoft.jinimemo.modelshare`,
 *   `com.ryujini.jinimemo.modelshare`)를 찾아볼 수 있습니다.
 * - 받다 만 파일은 "모델 있음"으로 보이지 않고, 기존 모델도 지켜집니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class JiniModelTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var tmp: File

    /** 시험에서는 1KB 넘으면 다 받은 것으로 봅니다(실제 모델은 1.6GB). */
    private val tiny = 1024L

    @Before
    fun setUp() {
        tmp = File(context.cacheDir, "model-test-" + System.nanoTime()).apply { mkdirs() }
        ModelDownloadBus.reset()
    }

    @After
    fun tearDown() {
        runCatching { tmp.deleteRecursively() }
        ModelDownloadBus.reset()
    }

    private fun store(): ModelStore = ModelStore(tmp, tiny)

    private fun writeModel(bytes: Int, name: String = JiniModel.FILE_NAME): File {
        val file = File(tmp, name)
        file.writeBytes(ByteArray(bytes) { 7 })
        return file
    }

    @Test
    fun theSharedModelIsTheQwenOneTheOtherJiniAppsUse() {
        // 2026-12-01 사용자 결정: 다섯 지니 앱의 공통 모델은 Qwen2.5-1.5B Instruct(약 1.6GB).
        assertEquals("qwen2.5-1.5b-instruct-q8.task", JiniModel.FILE_NAME)
        assertTrue(JiniModel.LABEL.contains("Qwen2.5-1.5B"))
        assertTrue(JiniModel.SIZE_LABEL.contains("1.6"))
        assertTrue(
            "지니메모와 같은 Hugging Face 주소를 씁니다",
            JiniModel.DEFAULT_URL.startsWith(
                "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/"
            )
        )
        // 저장 이름은 지니메모가 받아 두는 이름(`qwen2.5-1.5b-instruct-q8.task`)과 같은 규칙이고,
        // 주소의 파일 이름도 같은 모델(Qwen2.5-1.5B-Instruct …q8….task)입니다.
        assertEquals("qwen2.5-1.5b-instruct-q8.task", JiniModel.FILE_NAME)
        assertTrue(JiniModel.DEFAULT_URL.endsWith(".task"))
        assertTrue(
            JiniModel.DEFAULT_URL.substringAfterLast('/').lowercase()
                .startsWith("qwen2.5-1.5b-instruct")
        )
        assertTrue(ModelShare.looksLikeModel(JiniModel.FILE_NAME))
    }

    @Test
    fun anEmptyFolderHasNoModel() {
        val state = store().state()
        assertFalse(state.ready)
        assertEquals(0L, state.sizeBytes)
        assertTrue(state.summary.contains("모델 없음"))
    }

    @Test
    fun aFileBigEnoughIsAReadyModel() {
        writeModel(2048)
        val state = store().state()
        assertTrue(state.ready)
        assertEquals(2048L, state.sizeBytes)
        assertEquals("2KB", state.sizeLabel)
    }

    @Test
    fun aFileThatIsTooSmallIsNotAReadyModel() {
        writeModel(10)
        assertFalse("받다 만 파일은 모델로 보면 안 됩니다", store().ready())
    }

    @Test
    fun aLeftoverPartFileIsNeverTheModel() {
        writeModel(4096, JiniModel.FILE_NAME + ".part")
        assertFalse(store().ready())
    }

    @Test
    fun importCopiesTheFileAndReportsProgress() {
        val bytes = ByteArray(4096) { 3 }
        var lastDone = 0L
        var lastTotal = 0L
        val file = store().importFrom(ByteArrayInputStream(bytes), bytes.size.toLong()) { done, total ->
            lastDone = done
            lastTotal = total
        }
        assertTrue(file.isFile)
        assertEquals(4096L, file.length())
        assertEquals(4096L, lastDone)
        assertEquals(4096L, lastTotal)
        assertFalse("복사가 끝나면 .part 는 남지 않습니다", File(tmp, JiniModel.FILE_NAME + ".part").exists())
    }

    @Test
    fun aShortCopyIsRefusedAndTheOldModelSurvives() {
        val old = writeModel(2048)
        var refused = false
        try {
            store().importFrom(ByteArrayInputStream(ByteArray(100)), 4096L)
        } catch (t: IOException) {
            refused = true
        }
        assertTrue("끝까지 못 받았으면 실패해야 합니다", refused)
        assertEquals(2048L, old.length())
        assertEquals(old.length(), store().file.length())
    }

    @Test
    fun aTruncatedCopyBelowTheSmallestModelIsRefused() {
        var refused = false
        try {
            store().importFrom(ByteArrayInputStream(ByteArray(10)), null)
        } catch (t: IOException) {
            refused = true
        }
        assertTrue(refused)
        assertFalse(store().ready())
    }

    @Test
    fun deleteRemovesBothTheModelAndThePartialFile() {
        writeModel(2048)
        writeModel(512, JiniModel.FILE_NAME + ".part")
        store().delete()
        assertFalse(File(tmp, JiniModel.FILE_NAME).exists())
        assertFalse(File(tmp, JiniModel.FILE_NAME + ".part").exists())
    }

    @Test
    fun theFiveJiniAppsAreKnownAndJiniMemoIsAmongThem() {
        val authorities = ModelShare.AUTHORITIES
        assertTrue(authorities.contains("com.ryujini.cleanshieldbrowser.modelshare"))
        assertTrue(authorities.contains("com.ryujini.jinijanggi.modelshare"))
        assertTrue(authorities.contains("com.ryujini.jakolivesubtitle.modelshare"))
        assertTrue(authorities.contains("com.ryujini.jiniphoto.modelshare"))
        // 지니메모는 앱 id 가 달라 두 주소를 함께 엽니다.
        assertTrue(authorities.contains("com.jinisoft.jinimemo.modelshare"))
        assertTrue(authorities.contains("com.ryujini.jinimemo.modelshare"))
        assertEquals("지니메모", ModelShare.labelOf("com.jinisoft.jinimemo.modelshare"))
    }

    @Test
    fun peersNeverIncludeThisApp() {
        val peers = ModelShare.peers()
        assertFalse(peers.any { it.authority == ModelShare.SELF_AUTHORITY })
        assertTrue(peers.any { it.authority == "com.jinisoft.jinimemo.modelshare" })
        assertEquals(ModelShare.AUTHORITIES.size, peers.size + 1)
    }

    @Test
    fun theProviderOffersTheSameListToOtherApps() {
        // 두 목록이 따로 놀면 한쪽만 고쳐져 지니메모 모델을 못 찾습니다.
        assertEquals(ModelShare.AUTHORITIES, ModelShareProvider.peerAuthorities())
        assertTrue(ModelShareProvider.peerAuthorities().contains("com.jinisoft.jinimemo.modelshare"))
        assertTrue(ModelShareProvider.peerAuthorities().contains("com.ryujini.jinimemo.modelshare"))
    }

    @Test
    fun theManifestDeclaresTheBackgroundModelService() {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_SERVICES
        )
        val services = info.services?.map { it.name } ?: emptyList()
        assertTrue(
            "화면이 꺼져도 받게 하는 전경 서비스가 매니페스트에 있어야 합니다: " + services,
            services.any { it.endsWith("ModelDownloadService") }
        )
        val permissions = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        ).requestedPermissions?.toList() ?: emptyList()
        assertTrue(permissions.contains("android.permission.FOREGROUND_SERVICE"))
        assertTrue(
            "dataSync 전경 서비스에는 이 권한이 있어야 안드로이드가 오래 받게 해 줍니다",
            permissions.contains("android.permission.FOREGROUND_SERVICE_DATA_SYNC")
        )
        assertTrue(permissions.contains("android.permission.POST_NOTIFICATIONS"))
    }

    @Test
    fun theSameStoreIsWhatTheProviderSharesWithOtherApps() {
        // 이 앱이 받아 둔 모델은 같은 폴더(filesDir/models)에 놓여, 지니 앱들이 그대로 가져갑니다.
        assertEquals(ModelShareProvider.modelDir(context), ModelStore(context).dir)
        assertNotNull(ModelShareProvider.modelUri(JiniModel.FILE_NAME).toString())
        assertEquals(
            "content://com.jinisoft.jinimemo.modelshare/model/" + JiniModel.FILE_NAME,
            ModelShare.modelFileUri("com.jinisoft.jinimemo.modelshare", JiniModel.FILE_NAME).toString()
        )
        assertEquals(
            "content://com.jinisoft.jinimemo.modelshare/model",
            ModelShare.modelUri("com.jinisoft.jinimemo.modelshare", null).toString()
        )
    }

    @Test
    fun theNotificationLineShowsPercentAndSize() {
        ModelDownloadBus.start("온디바이스 모델 준비 중…")
        assertTrue(ModelDownloadBus.isRunning())
        ModelDownloadBus.progress("내려받는 중", 800_000_000L, 1_600_000_000L)
        val state = ModelDownloadBus.state()
        assertEquals(0.5f, state.percent)
        assertTrue(state.text.contains("50%"))
        assertTrue(state.text.contains("800MB"))
        assertTrue(state.text.contains("1.6GB"))
        ModelDownloadBus.finish("온디바이스 모델을 준비했습니다.", success = true)
        assertFalse(ModelDownloadBus.isRunning())
        assertTrue(ModelDownloadBus.state().text.contains("준비했습니다"))
    }

    @Test
    fun sizeTextIsReadable() {
        assertEquals("", JiniModel.sizeText(0))
        assertEquals("2KB", JiniModel.sizeText(2048))
        assertEquals("555MB", JiniModel.sizeText(555_000_000))
        assertEquals("1.6GB", JiniModel.sizeText(1_600_000_000))
    }
}

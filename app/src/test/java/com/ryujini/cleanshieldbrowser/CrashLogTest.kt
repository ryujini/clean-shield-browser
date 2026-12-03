package com.ryujini.cleanshieldbrowser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 오류 기록([CrashLog])이 파일로 제대로 적히고, 다시 읽히고, 지워지는지 확인합니다.
 *
 * 기록에는 시각·앱 버전·안드로이드 버전·스레드 이름·스택 전체가 들어가야 하고(사용자가 그 내용을
 * 보내 원인을 찾을 수 있어야 하므로), 아무것도 없을 때는 창을 띄우지 않도록 null 이어야 합니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CrashLogTest {

    private lateinit var context: Context
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        CrashLog.clear(context)
        CrashLog.clearStep(context)
        CrashLog.historyDir(context).listFiles()?.forEach { it.delete() }
    }

    @After
    fun tearDown() {
        Thread.setDefaultUncaughtExceptionHandler(previousHandler)
        CrashLog.clear(context)
        CrashLog.clearStep(context)
        CrashLog.historyDir(context).listFiles()?.forEach { it.delete() }
    }

    private fun fixedTime(text: String): Long =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA).parse(text)!!.time

    @Test
    fun theReportCarriesTimeVersionSdkThreadAndFullStack() {
        val time = fixedTime("2026-11-30 23:20:11")
        val boom = IllegalStateException("목록을 열다가 죽었어요", RuntimeException("원인"))

        val text = CrashLog.format(
            throwable = boom,
            threadName = "main",
            now = time,
            versionName = "2.1.9",
            versionCode = 21,
            release = "14",
            sdkInt = 34,
            device = "samsung SM-G991N"
        )

        assertTrue("시각이 들어가야 합니다: " + text, text.contains("시각: 2026-11-30 23:20:11"))
        assertTrue("앱 버전(이름·코드)이 들어가야 합니다", text.contains("앱: 2.1.9 (21)"))
        assertTrue("안드로이드 버전이 들어가야 합니다", text.contains("안드로이드: 14 (SDK 34)"))
        assertTrue("기기 이름이 들어가야 합니다", text.contains("기기: samsung SM-G991N"))
        assertTrue("스레드 이름이 들어가야 합니다", text.contains("스레드: main"))
        // 스택 전체: 예외 이름·메시지, 원인(Caused by), 그리고 이 테스트의 호출 지점까지.
        assertTrue("예외 이름과 메시지가 있어야 합니다", text.contains("java.lang.IllegalStateException: 목록을 열다가 죽었어요"))
        assertTrue("원인이 붙어 있어야 합니다", text.contains("Caused by: java.lang.RuntimeException: 원인"))
        assertTrue("스택 트레이스 줄이 있어야 합니다", text.contains("at com.ryujini.cleanshieldbrowser.CrashLogTest"))
    }

    @Test
    fun theReportIsWrittenToDiskAndReadBack() {
        assertNull("처음에는 기록이 없어야 합니다", CrashLog.peek(context))
        val time = fixedTime("2026-11-30 23:22:00")

        assertTrue(CrashLog.record(context, RuntimeException("테스트 오류"), "main", time))

        assertTrue("앱 안에 파일이 실제로 생겨야 합니다", File(context.filesDir, CrashLog.FILE_NAME).isFile)
        val saved = CrashLog.peek(context)
        assertNotNull("저장한 기록을 다시 읽을 수 있어야 합니다", saved)
        assertTrue(saved!!.contains("테스트 오류"))
        assertTrue(saved.contains("시각: 2026-11-30 23:22:00"))
        assertTrue(saved.contains("스레드: main"))
    }

    @Test
    fun everyCrashIsAlsoKeptInTheHistoryFolder() {
        CrashLog.record(context, RuntimeException("첫 번째"), "main", fixedTime("2026-11-30 23:30:00"))

        val kept = CrashLog.historyDir(context).listFiles { file -> file.isFile } ?: emptyArray()
        assertTrue("지난 오류가 crashlogs 폴더에 남아야 합니다: " + kept.map { it.name }, kept.size == 1)
        assertTrue("파일 이름에 시각이 들어가야 합니다", kept[0].name.startsWith("crash-20261130-233000"))

        // 창에서 보여 줄 기록을 지워도, 나중에 꺼내 볼 사본은 그대로 남습니다.
        CrashLog.clear(context)
        assertNull("창에 보여 줄 기록은 지워집니다", CrashLog.peek(context))
        val stillThere = CrashLog.historyDir(context).listFiles { file -> file.isFile } ?: emptyArray()
        assertTrue("사본은 남아 있어야 합니다", stillThere.isNotEmpty())
    }

    @Test
    fun onlyTheLatestTenCrashesAreKept() {
        val base = fixedTime("2026-11-30 23:40:00")
        for (index in 0 until 12) {
            CrashLog.saveHistory(context, "오류 " + index, base + index * 60_000L)
        }
        val kept = CrashLog.historyDir(context).listFiles { file -> file.isFile && file.name.endsWith(".txt") }
            ?: emptyArray()
        assertTrue("최근 10개만 남아야 합니다: " + kept.map { it.name }, kept.size == 10)
        assertTrue("가장 최근 것이 남아야 합니다", kept.any { it.name.endsWith("235100.txt") })
        assertFalse("가장 오래된 것은 지워져야 합니다", kept.any { it.name.endsWith("234000.txt") })
    }

    @Test
    fun aBlankFileIsNotTreatedAsACrash() {
        File(context.filesDir, CrashLog.FILE_NAME).writeText("  \n\n ")
        assertNull("빈 파일은 기록이 아닙니다", CrashLog.peek(context))
    }

    @Test
    fun aThrowableWithoutMessageStillGetsAReport() {
        val text = CrashLog.format(RuntimeException(), "worker", 0L)
        assertTrue("예외 이름은 남아야 합니다: " + text, text.contains("java.lang.RuntimeException"))
        assertTrue("스택 트레이스 줄이 있어야 합니다", text.contains("at com.ryujini.cleanshieldbrowser.CrashLogTest"))
        assertTrue("스레드 이름이 들어가야 합니다", text.contains("스레드: worker"))
    }

    @Test
    fun aHugeMessageIsCutToAReasonableSize() {
        val text = CrashLog.format(RuntimeException("x".repeat(300_000)), "main", 0L)
        assertTrue("기록이 끝없이 길어지면 안 됩니다: " + text.length, text.length < 210_000)
        assertTrue("잘랐다는 사실을 알려야 합니다", text.contains("잘라 냈어요"))
    }

    @Test
    fun theLastStepIsRememberedUntilCleared() {
        assertNull("처음에는 메모가 없어야 합니다", CrashLog.peekStep(context))

        CrashLog.step(context, "다운로드 목록 · 첫 장면 읽기: 지니녹화_20261130.mp4")

        val step = CrashLog.peekStep(context)
        assertNotNull("하는 일을 적어 두어야 합니다", step)
        assertTrue(step!!.contains("지니녹화_20261130.mp4"))
        assertTrue("앱 버전도 함께 남겨, 예전 판의 메모인지 알 수 있어야 합니다", step.contains(BuildConfig.VERSION_NAME))

        CrashLog.clearStep(context)
        assertNull("일이 끝나면 지워야 합니다", CrashLog.peekStep(context))
    }

    @Test
    fun installSetsAHandlerAndDoesNotStackIt() {
        CrashLog.install(context)
        val handler = Thread.getDefaultUncaughtExceptionHandler()
        assertNotNull("오류를 잡는 처리기가 달려야 합니다", handler)

        // MainActivity 가 다시 만들어질 때마다 불러도 처리기가 겹쳐 달리지 않아야 합니다.
        CrashLog.install(context)
        assertSame(handler, Thread.getDefaultUncaughtExceptionHandler())
    }

    @Test
    fun savingToAFileNeverCrashesTheApp() {
        // 폰에 쓸 곳이 없거나 MediaStore 가 막혀 있어도 예외 없이 null 을 돌려주어야 합니다.
        val name = CrashLog.export(context, CrashLog.format(RuntimeException("저장 시험"), "main", 0L))
        assertTrue("저장에 성공하면 파일 이름, 실패하면 null", name == null || name.endsWith(".txt"))
    }

    @Test
    fun aCrashIsSavedToDownloadsWithoutAnyTap() {
        val time = fixedTime("2026-12-04 08:15:00")
        var exportedText: String? = null
        var exportedName: String? = null
        val name = CrashLog.autoSave(
            context,
            IllegalStateException("시작하자마자 꺼졌어요"),
            "main",
            time
        ) { _, text, at ->
            exportedText = text
            exportedName = CrashLog.exportName(at)
            CrashLog.exportName(at)
        }

        assertEquals("지니오류기록_20261204-081500.txt", name)
        assertEquals("자동 저장 이름이 수동 저장과 같아야 합니다", CrashLog.exportName(time), exportedName)
        assertTrue(
            "다운로드로 넘긴 본문에 예외가 있어야 합니다",
            exportedText != null && exportedText!!.contains("시작하자마자 꺼졌어요")
        )
        assertEquals("앱 안 기록과 같은 본문이어야 합니다", CrashLog.peek(context), exportedText!!.trim())
        val kept = CrashLog.historyDir(context).listFiles { file -> file.isFile } ?: emptyArray()
        assertTrue("지난 오류 폴더에도 남아야 합니다", kept.size == 1)
    }

    @Test
    fun theCrashHandlerSavesTheFileBeforeItHandsOver() {
        val source = File(
            listOf(File("src/main"), File("app/src/main")).first { it.isDirectory },
            "java/com/ryujini/cleanshieldbrowser/CrashLog.kt"
        ).readText()
        val handler = source.indexOf("setDefaultUncaughtExceptionHandler")
        val save = source.indexOf("autoSave(app, throwable")
        val handOver = source.indexOf("previous.uncaughtException")
        assertTrue("처리기 안에서 부릅니다", handler >= 0 && save > handler)
        assertTrue("예전 처리기로 넘기기 전에 먼저 저장합니다", handOver > save)
        assertTrue("저장 실패도 앱을 죽이지 않게 감쌉니다", source.contains("catch (t: Throwable) {"))
    }
}

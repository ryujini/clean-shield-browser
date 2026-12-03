package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 작은 창(PiP) UI 겹침 수정이 소스에서 되돌려지지 않았는지 (v2.2.4, 요구사항 2).
 *
 * 사용자 스크린샷 제보: m.youtube.com 영상을 틀고 홈으로 나가 작은 창이 뜨면, 상단 주소창과
 * 하단 툴바가 작은 창 안에 함께 쪼그라들어 영상을 가렸습니다. 액티비티 화면 자체를 만드는
 * 테스트는 이 환경에서 너무 무거워, 고친 자리가 그대로 남아 있는지 소스로 확인합니다.
 *
 *  - PiP 진입/종료에서 브라우저 UI 를 걷고 되돌리는지
 *  - PiP 동안 페이지 로딩·스크롤이 바를 되살리지 못하게 막았는지
 *  - 전체화면이 아닌 인라인 영상도 PiP 로 이어지고 WebView 가 쉬지 않는지
 */
class PipV224Test {

    private val main: File = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }

    private fun read(relative: String): String = File(main, relative).readText()

    /** 주석을 뺀 코드만 남깁니다(설명 속 '바를 숨깁니다' 같은 말에 흔들리지 않게). */
    private fun codeOnly(source: String): String {
        val kept = ArrayList<String>()
        var inBlock = false
        for (line in source.lines()) {
            val trimmed = line.trim()
            when {
                inBlock -> if (trimmed.contains("*/")) inBlock = false
                trimmed.startsWith("/*") -> if (!trimmed.contains("*/")) inBlock = true
                trimmed.startsWith("*") -> Unit
                trimmed.startsWith("//") -> Unit
                else -> kept.add(line)
            }
        }
        return kept.joinToString("\n")
    }

    private val activity: String by lazy { codeOnly(read("java/com/ryujini/cleanshieldbrowser/MainActivity.kt")) }

    @Test
    fun pipEntryHidesEveryPieceOfBrowserChrome() {
        val start = activity.indexOf("private fun applyPipChrome(")
        assertTrue("PiP 에서 UI 를 걷는 함수가 있어야 합니다", start >= 0)
        val body = activity.substring(start, minOf(activity.length, start + 2200))
        assertTrue("상단 주소창을 숨깁니다", body.contains("topBar.visibility = View.GONE"))
        assertTrue("하단 툴바를 숨깁니다", body.contains("bottomBar.visibility = View.GONE"))
        assertTrue("진행 막대도 숨깁니다", body.contains("progressBar.visibility = View.GONE"))
        assertTrue("오프닝 건너뛰기 단추도 숨깁니다", body.contains("fullscreenSkip?.visibility = View.GONE"))
        assertTrue("돌아오면 다시 보여 줍니다", body.contains("bottomBar.visibility = View.VISIBLE"))
    }

    @Test
    fun pipModeChangeSwitchesChromeAndVideoFill() {
        val start = activity.indexOf("override fun onPictureInPictureModeChanged(")
        assertTrue(start >= 0)
        val body = activity.substring(start, minOf(activity.length, start + 2000))
        assertTrue("들어갈 때 UI 를 걷습니다", body.contains("applyPipChrome(true)"))
        assertTrue("들어갈 때 영상만 꽉 차게 고정합니다", body.contains("enterPipVideoFill()"))
        assertTrue("나올 때 영상 스타일을 되돌립니다", body.contains("restorePipVideo()"))
        assertTrue("나올 때 UI 를 되돌립니다", body.contains("applyPipChrome(false)"))
        assertTrue(
            "페이지가 다시 그려지며 바를 되살리는 경우를 한 번 더 막습니다",
            body.contains("if (inPip) applyPipChrome(true)")
        )
    }

    @Test
    fun pageLoadsAndScrollCannotBringTheBarsBackInsidePip() {
        val showBars = activity.substring(
            activity.indexOf("private fun showBars()"),
            activity.indexOf("private fun showBars()") + 500
        )
        assertTrue("showBars 는 PiP 동안 아무 일도 하지 않아야 합니다", showBars.contains("if (pipChromeHidden || inPip) return"))
        val resetBars = activity.substring(
            activity.indexOf("private fun resetBars()"),
            activity.indexOf("private fun resetBars()") + 400
        )
        assertTrue("resetBars 도 같습니다", resetBars.contains("if (pipChromeHidden || inPip) return"))
        val hideBars = activity.substring(
            activity.indexOf("private fun hideBars()"),
            activity.indexOf("private fun hideBars()") + 400
        )
        assertTrue("hideBars 도 같습니다", hideBars.contains("if (pipChromeHidden || inPip) return"))
    }

    @Test
    fun inlineVideoAlsoGoesToPipAndKeepsTheWebViewAwake() {
        assertTrue(
            "전체화면이 아닌 인라인 영상도 작은 창으로 이어집니다",
            activity.contains("val fromInlineVideo = !fromFullscreen && !fromPlayer && inlineVideoPlaying")
        )
        assertTrue(
            "홈으로 나가도 WebView 를 쉬게 하지 않아 영상이 멈추지 않습니다",
            activity.contains("pipNow || inlineVideoPlaying ||")
        )
        assertTrue("영상 재생 상태를 주기적으로 확인합니다", activity.contains("Scripts.INLINE_VIDEO_PLAYING"))
        // v2.3.2: 1초마다 스타일을 되돌렸다 걸던 PIP_KEEP_PLAYING 대신, 가벼운 PIP_KEEP 으로
        // 멈춰 있을 때만 재생을 밀고 영상이 갈아 붙었을 때만 다시 꽉 채웁니다.
        assertTrue("PiP 안에서도 계속 가볍게 지켜봅니다", activity.contains("Scripts.PIP_KEEP"))
    }

    @Test
    fun theUpdatePathNoLongerUsesDownloadManager() {
        val updater = codeOnly(read("java/com/ryujini/cleanshieldbrowser/Updater.kt"))
        assertFalse("업데이터가 아직 DownloadManager 를 씁니다", updater.contains("DownloadManager"))
        assertFalse("MainActivity 가 아직 DownloadManager 로 업데이트를 받습니다", activity.contains("DownloadManager"))
        val service = codeOnly(read("java/com/ryujini/cleanshieldbrowser/UpdateDownloadService.kt"))
        assertTrue("새 버전은 앱 전용 폴더로 직접 받습니다", service.contains("Updater.updateDir(this)"))
        assertTrue(
            "완료 알림은 바로 설치 화면을 엽니다",
            service.contains("Updater.installIntent(this, file)")
        )
        assertTrue(
            "설치 화면이 APK 를 읽을 수 있게 읽기 허용을 싣습니다",
            service.contains("Intent.FLAG_GRANT_READ_URI_PERMISSION")
        )
    }

    @Test
    fun manifestAllowsTheInAppInstallerAndTheDownloadService() {
        val manifest = read("AndroidManifest.xml")
        assertTrue(
            "앱 안 설치 화면을 열려면 REQUEST_INSTALL_PACKAGES 가 필요합니다",
            manifest.contains("android.permission.REQUEST_INSTALL_PACKAGES")
        )
        assertTrue(
            "업데이터 서비스는 dataSync 전경 서비스로 선언합니다",
            manifest.contains("android:name=\".UpdateDownloadService\"")
        )
        // 새로 만든 서비스 하나가 dataSync 형식으로 선언되어 있어야 합니다.
        val serviceBlock = manifest.substring(manifest.indexOf("android:name=\".UpdateDownloadService\""))
            .take(220)
        assertTrue(serviceBlock.contains("foregroundServiceType=\"dataSync\""))
        val paths = read("res/xml/file_paths.xml")
        assertTrue("캐시의 updates 폴더를 설치 화면에 넘길 수 있어야 합니다", paths.contains("path=\"updates/\""))
    }
}

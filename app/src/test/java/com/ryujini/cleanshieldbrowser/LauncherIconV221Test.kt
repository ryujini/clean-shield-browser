package com.ryujini.cleanshieldbrowser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 앱 설치 아이콘이 **핑크에서 요정 녹색으로** 바뀌었는지, 그리고 v2.2.1 의 다른 수정이
 * 소스에서 되돌려지지 않았는지 검사합니다 (요구사항 2·3·4·5).
 *
 * 아이콘 그림은 `tools/recolor_launcher_icon.py` 로 색만 바꿨기 때문에, 모양(파일 크기)은 그대로
 * 이고 색만 달라야 합니다. 그래서 여기서는
 *  1) 다섯 밀도의 PNG 가 모두 있는지,
 *  2) 핑크 픽셀이 하나도 남지 않았는지,
 *  3) 색이 있는 픽셀의 색조가 초록 계열이고 에메랄드 몸통 색이 있는지
 * 를 봅니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LauncherIconV221Test {

    private val res: File = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    /** 밀도별 (ic_launcher, ic_launcher_foreground, ic_launcher_round) 크기. */
    private val expected = linkedMapOf(
        "mdpi" to Triple(48, 108, 48),
        "hdpi" to Triple(72, 162, 72),
        "xhdpi" to Triple(96, 216, 96),
        "xxhdpi" to Triple(144, 324, 144),
        "xxxhdpi" to Triple(192, 432, 192)
    )

    private val names = listOf("ic_launcher", "ic_launcher_foreground", "ic_launcher_round")

    @Test
    fun everyDensityHasTheThreeLauncherPngs() {
        for ((density, sizes) in expected) {
            val folder = File(res, "mipmap-$density")
            assertTrue("$folder 폴더가 있어야 합니다", folder.isDirectory)
            for ((name, size) in listOf(
                "ic_launcher" to sizes.first,
                "ic_launcher_foreground" to sizes.second,
                "ic_launcher_round" to sizes.third
            )) {
                val file = File(folder, name + ".png")
                assertTrue("$file 이 있어야 합니다", file.isFile)
                val bitmap = decode(file)
                assertEquals("$density/$name 너비", size, bitmap.width)
                assertEquals("$density/$name 높이", size, bitmap.height)
            }
        }
    }

    @Test
    fun noPinkPixelIsLeft() {
        for ((density, _) in expected) {
            for (name in names) {
                val bitmap = decode(File(File(res, "mipmap-$density"), name + ".png"))
                var pink = 0
                for (y in 0 until bitmap.height) {
                    for (x in 0 until bitmap.width) {
                        val argb = bitmap.getPixel(x, y)
                        if (argb ushr 24 == 0) continue
                        val r = (argb shr 16) and 0xFF
                        val g = (argb shr 8) and 0xFF
                        val b = argb and 0xFF
                        // 핑크: 빨강이 가장 크고, 초록이 파랑보다 작고, 색이 살아 있는 픽셀.
                        if (r > g && r > b && g < b && (r - minOf(g, b)) >= 20) pink++
                    }
                }
                assertEquals("$density/$name 에 핑크가 남아 있습니다", 0, pink)
            }
        }
    }

    @Test
    fun theFairyIsNowGreenAndMint() {
        for ((density, _) in expected) {
            for (name in names) {
                val bitmap = decode(File(File(res, "mipmap-$density"), name + ".png"))
                var colored = 0
                var greenish = 0
                var emeraldBody = 0
                for (y in 0 until bitmap.height) {
                    for (x in 0 until bitmap.width) {
                        val argb = bitmap.getPixel(x, y)
                        if (argb ushr 24 == 0) continue
                        val r = (argb shr 16) and 0xFF
                        val g = (argb shr 8) and 0xFF
                        val b = argb and 0xFF
                        val (hue, saturation, brightness) = hueSaturationBrightness(r, g, b)
                        if (saturation < 0.15f) continue // 흰 바탕·회색 테두리
                        colored++
                        if (hue in 90f..200f) greenish++
                        // 몸통의 에메랄드: 색조 130~175, 채도 0.55 이상
                        if (hue in 130f..175f && saturation >= 0.55f && brightness in 0.40f..0.95f) emeraldBody++
                    }
                }
                if (colored == 0) fail("$density/$name 에 색이 있는 픽셀이 없습니다")
                val ratio = greenish.toDouble() / colored
                assertTrue(
                    "$density/$name 의 색 픽셀 대부분이 초록이어야 합니다 (실제 ${"%.3f".format(ratio)})",
                    ratio >= 0.98
                )
                assertTrue("$density/$name 에 에메랄드 몸통 색이 있어야 합니다", emeraldBody > 0)
            }
        }
    }

    // ---------------------------------------------------------------- 소스 되돌림 감시

    private val main: File = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }

    private fun read(relative: String): String = File(main, relative).readText()

    /** (색조 0~360, 채도 0~1, 밝기 0~1). android.graphics.Color.RGBToHSB 대신 직접 셉니다. */
    private fun hueSaturationBrightness(r: Int, g: Int, b: Int): Triple<Float, Float, Float> {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val max = maxOf(rf, gf, bf)
        val min = minOf(rf, gf, bf)
        val delta = max - min
        val saturation = if (max <= 0f) 0f else delta / max
        val hue = when {
            delta <= 0f -> 0f
            max == rf -> 60f * (((gf - bf) / delta) % 6f)
            max == gf -> 60f * (((bf - rf) / delta) + 2f)
            else -> 60f * (((rf - gf) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        return Triple(hue, saturation, max)
    }

    private fun decode(file: File): Bitmap {
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
        assertTrue("${file.name} 을 읽지 못했습니다", bitmap != null)
        return bitmap
    }

    /**
     * v2.2.1 의 크래시 원인: `TextView(this).apply { … }` 안에서 `handler` 를 쓰면 필드가 아니라
     * `View.getHandler()` 가 잡혀, 창을 닫아 뷰가 떨어지는 순간 null 이 되어 앱이 꺼집니다.
     * 그래서 뷰 블록 안에서는 반드시 `this@MainActivity.handler` 를 써야 합니다.
     */
    @Test
    fun noViewScopeUsesTheViewsOwnHandler() {
        val source = read("java/com/ryujini/cleanshieldbrowser/MainActivity.kt")
        val offenders = viewScopeHandlerLines(source)
        assertTrue(
            "뷰 블록 안에서 View.getHandler() 를 잡는 곳이 있습니다: $offenders",
            offenders.isEmpty()
        )
    }

    @Test
    fun theTwoDownloadButtonsPostThroughTheActivityHandler() {
        val source = read("java/com/ryujini/cleanshieldbrowser/MainActivity.kt")
        assertEquals(
            "설정 창·영상 다운로드 창의 목록 열기는 this@MainActivity.handler 로 미뤄야 합니다",
            2,
            Regex("this@MainActivity\\.handler\\.post \\{ showDownloadsList\\(\\) \\}").findAll(source).count()
        )
        assertTrue(
            "탭 격자의 ✕ 도 액티비티 핸들러를 써야 합니다",
            source.contains("this@MainActivity.handler.postDelayed({ if (!isFinishing && !isDestroyed) showTabSwitcher() }, 200)")
        )
        assertFalse(
            "closeAllModals() 뒤에 뷰 핸들러로 목록을 열면 또 꺼집니다",
            Regex("closeAllModals\\(\\)\\s*\\n\\s*handler\\.post").containsMatchIn(source)
        )
    }

    /** 완료 알림은 크롬이 가로채는 신호 대신 지니브라우저를 열어야 합니다. */
    @Test
    fun theDoneNotificationOpensTheAppNotTheDownloadManagerScreen() {
        val service = codeOnly(read("java/com/ryujini/cleanshieldbrowser/DownloadService.kt"))
        assertFalse(
            "완료 알림이 ACTION_VIEW_DOWNLOADS 를 보내면 크롬 다운로드 화면이 열립니다",
            service.contains("DownloadManager.ACTION_VIEW_DOWNLOADS")
        )
        assertTrue(service.contains("MainActivity.EXTRA_OPEN_DOWNLOADS"))

        val activity = read("java/com/ryujini/cleanshieldbrowser/MainActivity.kt")
        assertTrue(activity.contains("const val EXTRA_OPEN_DOWNLOADS = \"open_downloads\""))
        assertTrue("앱이 이미 떠 있을 때도 받아야 합니다", activity.contains("override fun onNewIntent"))
        assertTrue(activity.contains("openDownloadsIfAsked(intent)"))
    }

    /**
     * MainActivity 소스에서, 뷰(`TextView(this).apply { … }` 등) 블록 **안**에 있는데
     * `this@MainActivity.handler` 가 아닌 `handler` 를 쓰는 줄 번호를 찾습니다.
     */
    private fun viewScopeHandlerLines(source: String): List<Int> {
        val viewCtor = Regex(
            "\\b(TextView|LinearLayout|FrameLayout|Button|ImageButton|ImageView|Switch|ScrollView|" +
                "EditText|CheckBox|RadioButton|View|SeekBar|ProgressBar|WebView|Space)\\s*\\("
        )
        val lambdaStart = Regex("\\.(apply|run|also|let|with)\\s*\\{")
        val lines = source.lines()
        val stack = ArrayDeque<Boolean>()
        val offenders = ArrayList<Int>()

        for ((index, line) in lines.withIndex()) {
            val code = stripCommentsAndStrings(line)
            val openers = ArrayList<Boolean>()
            for (match in lambdaStart.findAll(code)) {
                val receiverHere = code.substring(0, match.range.first)
                val lookBack = lines.subList(maxOf(0, index - 4), index).joinToString("\n")
                val isView = viewCtor.containsMatchIn(receiverHere) || viewCtor.containsMatchIn(lookBack)
                openers.add(isView)
            }

            val isHandlerLine = code.contains("handler.") &&
                !code.contains("this@MainActivity.handler") &&
                !code.contains("SslErrorHandler") &&
                !code.contains("override fun")
            if (isHandlerLine && stack.any { it }) offenders.add(index + 1)

            val pending = openers.toMutableList()
            for (ch in code) {
                when (ch) {
                    '{' -> stack.addLast(if (pending.isEmpty()) false else pending.removeAt(0))
                    '}' -> if (stack.isNotEmpty()) stack.removeLast()
                }
            }
        }
        return offenders
    }

    /** 주석을 뺀 코드만 남깁니다(설명에 적힌 예전 이름 때문에 검사가 흔들리지 않게). */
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

    /** 문자열·주석 안의 중괄호를 세지 않도록 지웁니다. */
    private fun stripCommentsAndStrings(line: String): String {
        var out = line
        out = Regex("\"[^\"\\n]*\"").replace(out, "\"\"")
        out = Regex("'[^'\\n]*'").replace(out, "''")
        out = Regex("//.*").replace(out, "")
        return out
    }
}

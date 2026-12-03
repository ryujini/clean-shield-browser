package com.ryujini.cleanshieldbrowser

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 앱이 예기치 않게 꺼졌을 때 그 까닭을 **파일로** 남깁니다 (v2.1.9).
 *
 * 사용자가 "다운로드 목록을 열면 앱이 그냥 꺼진다" 고 알려 왔습니다. 화면을 여는 코드는 이미
 * `try/catch` 로 감싸여 있어 어디서 죽는지 알 수 없으므로, 다음 세 가지를 남깁니다.
 *
 *  1. 처리되지 않은 예외가 나면 시각·앱 버전·안드로이드 버전·스레드 이름과 함께 스택 트레이스
 *     전체를 `filesDir/last_crash.txt` 에 적습니다. 앱을 다시 켜면 이 기록을 창으로 보여 주고,
 *     창에서 `복사` 또는 `파일로 저장` 을 눌러 바로 보낼 수 있습니다.
 *  2. 지난 오류들은 `filesDir/crashlogs/crash-<시각>.txt` 로 차곡차곡 남겨 둡니다(최근 10개).
 *     창을 닫아도 파일은 남으므로 나중에 다시 꺼내 볼 수 있습니다.
 *  3. 스택조차 남기지 못하는 네이티브 오류(예: 잘린 MP4 를 `MediaMetadataRetriever` 가 읽다
 *     프로세스가 죽는 경우)를 잡기 위해, 위험한 일을 하는 동안에만 `filesDir/last_step.txt` 에
 *     "지금 하던 일" 을 적어 둡니다. 일이 끝나면 지웁니다. 다음에 앱을 켰을 때 이 메모가 남아
 *     있으면, 스택 없이 꺼졌다는 것과 마지막으로 하던 일을 함께 보여 줍니다.
 *
 * 기록은 모두 이 기기 안에만 남습니다. 사용자가 `복사` 를 누르면 클립보드로, `파일로 저장` 을
 * 누르면 Download/CleanShield 폴더로 사본이 갑니다. 그 전에는 어디로도 나가지 않습니다.
 *
 * 처리기는 무슨 일이 있어도 스스로 예외를 던지지 않도록 모든 줄을 `try/catch` 로 감쌌습니다.
 * 예전 처리기(안드로이드 기본 처리기)로 넘겨주는 일도 빠뜨리지 않습니다.
 */
object CrashLog {

    const val FILE_NAME = "last_crash.txt"

    /** 꺼지기 직전에 하던 일을 적어 두는 작은 메모(스택을 남기지 못하는 오류를 잡기 위한 것). */
    const val STEP_FILE_NAME = "last_step.txt"

    /** 지난 오류들을 모아 두는 폴더 이름 (`filesDir` 아래). */
    const val HISTORY_DIR = "crashlogs"

    /** 보관해 두는 오류 기록의 최대 개수. 넘치면 오래된 것부터 지웁니다. */
    private const val HISTORY_KEEP = 10

    private const val TAG = "CrashLog"

    /** 기록이 끝없이 길어지지 않게 하는 안전선. 보통 스택 트레이스는 이보다 훨씬 짧습니다. */
    private const val MAX_CHARS = 200_000

    private const val TIME_PATTERN = "yyyy-MM-dd HH:mm:ss"
    private const val FILE_TIME_PATTERN = "yyyyMMdd-HHmmss"

    /** `파일로 저장` 할 때 Download 폴더 안에 들어갈 하위 폴더. */
    private const val DOWNLOAD_FOLDER = "CleanShield"

    @Volatile
    private var installed = false

    // ---------------------------------------------------------------- 설치

    /**
     * 처리되지 않은 예외를 잡는 기본 처리기를 답니다. `MainActivity.onCreate` 맨 앞에서 부릅니다.
     * 여러 번 불러도 한 번만 답니다(화면을 다시 만들 때마다 불러도 처리기가 겹치지 않습니다).
     */
    fun install(context: Context) {
        try {
            if (installed) return
            installed = true
            val app = context.applicationContext ?: context
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                // 1) 먼저 기록합니다. 예전 처리기가 프로세스를 끝내 버리면 그 뒤에는 못 적습니다.
                // v2.3.4 (사용자 지시): 앱이 시작하자마자 꺼지면 화면의 [파일로 저장] 을 누를 수
                // 없어 기록을 꺼낼 방법이 없었습니다. 이제는 크래시 처리기 안에서 곧바로
                // 공개 다운로드 폴더(Download/CleanShield)에 사본을 써 두고, 그 뒤에 예전
                // 처리기로 넘겨 프로세스를 마무리합니다.
                try {
                    autoSave(app, throwable, thread?.name ?: "?")
                } catch (t: Throwable) {
                    Log.d(TAG, "오류를 적지 못했습니다", t)
                }
                // 2) 예전 처리기로 넘겨 안드로이드가 하던 마무리(프로세스 종료 등)를 그대로 하게 합니다.
                if (previous != null && previous !== Thread.getDefaultUncaughtExceptionHandler()) {
                    try {
                        previous.uncaughtException(thread, throwable)
                        return@setDefaultUncaughtExceptionHandler
                    } catch (t: Throwable) {
                        Log.d(TAG, "예전 처리기가 실패했습니다", t)
                    }
                }
                // 3) 넘겨줄 처리기가 없으면 안드로이드 기본처럼 프로세스를 끝냅니다.
                try {
                    Process.killProcess(Process.myPid())
                } catch (t: Throwable) {
                }
                try {
                    System.exit(10)
                } catch (t: Throwable) {
                }
            }
        } catch (t: Throwable) {
            // 처리기를 달지 못해도 앱은 그대로 쓸 수 있어야 합니다.
            Log.d(TAG, "오류 처리기를 달지 못했습니다", t)
        }
    }

    // ---------------------------------------------------------------- 기록

    /**
     * 예외 하나를 지금 시각 기준으로 기록합니다. 창에 보여 줄 `last_crash.txt` 와 나중에 다시
     * 꺼내 볼 `crashlogs/` 사본을 함께 남깁니다. 하나라도 적었으면 true.
     */
    fun record(
        context: Context,
        throwable: Throwable,
        threadName: String = Thread.currentThread().name ?: "?",
        now: Long = System.currentTimeMillis()
    ): Boolean {
        return try {
            val text = format(throwable, threadName, now)
            writeFile(file(context), text)
            saveHistory(context, text, now)
            true
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * v2.3.4 (사용자 지시): 예외가 잡히는 **즉시**, 사용자가 아무것도 누르지 않아도
     * 공개 다운로드 폴더에 `지니오류기록_yyyyMMdd-HHmmss.txt` 사본을 남깁니다.
     *
     * 사용자가 [파일로 저장] 을 눌렀을 때와 **같은 자리(Download/CleanShield)·같은 이름**이라,
     * 앱이 바로 꺼져도 [내 파일] 에서 그 파일을 찾아 보낼 수 있습니다. 앱 안 기록
     * (`last_crash.txt`)과 지난 오류 사본(`crashlogs/`)도 함께 남깁니다.
     *
     * @param exportTo 실제 파일을 쓰는 통로. 테스트에서 갈아 끼울 수 있게 열어 둡니다.
     * @return 저장한 파일 이름, 못 하면 null.
     */
    fun autoSave(
        context: Context,
        throwable: Throwable,
        threadName: String = Thread.currentThread().name ?: "?",
        now: Long = System.currentTimeMillis(),
        exportTo: (Context, String, Long) -> String? = { app, text, at -> export(app, text, at) }
    ): String? {
        return try {
            val text = format(throwable, threadName, now)
            writeFile(file(context), text)
            saveHistory(context, text, now)
            exportTo(context, text, now)
        } catch (t: Throwable) {
            Log.d(TAG, "오류 기록을 다운로드 폴더에 남기지 못했습니다", t)
            null
        }
    }

    /** 지난 오류를 `crashlogs/crash-<시각>.txt` 로 남기고, 오래된 것은 지웁니다. */
    fun saveHistory(context: Context, text: String, now: Long = System.currentTimeMillis()): File? {
        return try {
            val dir = historyDir(context)
            dir.mkdirs()
            val target = File(dir, "crash-" + fileTime(now) + ".txt")
            writeFile(target, text)
            pruneHistory(dir)
            target
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * 스택 기록의 본문을 만듭니다. 파일에 쓰지 않는 순수한 함수라 테스트로 확인할 수 있습니다.
     * 필요한 정보는 시각, 앱 버전(이름·코드), 안드로이드 버전(릴리스·SDK), 스레드 이름, 스택 전체입니다.
     */
    fun format(
        throwable: Throwable,
        threadName: String,
        now: Long,
        versionName: String = BuildConfig.VERSION_NAME,
        versionCode: Int = BuildConfig.VERSION_CODE,
        release: String = Build.VERSION.RELEASE ?: "",
        sdkInt: Int = Build.VERSION.SDK_INT,
        device: String = (Build.MANUFACTURER + " " + Build.MODEL).trim()
    ): String {
        val stack = try {
            Log.getStackTraceString(throwable)
        } catch (t: Throwable) {
            plainStackTrace(throwable)
        }
        val body = StringBuilder()
        body.append("=== 지니브라우저 오류 기록 ===\n")
        body.append("시각: ").append(formatTime(now)).append('\n')
        body.append("앱: ").append(versionName).append(" (").append(versionCode).append(")\n")
        body.append("안드로이드: ").append(release).append(" (SDK ").append(sdkInt).append(")\n")
        if (device.isNotBlank()) body.append("기기: ").append(device).append('\n')
        body.append("스레드: ").append(threadName.ifBlank { "?" }).append('\n')
        body.append("--- 스택 트레이스 ---\n")
        body.append(if (stack.isBlank()) "(스택 없음: " + throwable.javaClass.name + ")" else stack)
        if (!body.endsWith("\n")) body.append('\n')
        val text = body.toString()
        return if (text.length > MAX_CHARS) {
            text.substring(0, MAX_CHARS) + "\n…(기록이 너무 길어 뒤쪽은 잘라 냈어요)\n"
        } else {
            text
        }
    }

    /** 저장된 오류 기록. 없거나 비어 있으면 null. */
    fun peek(context: Context): String? = readFile(file(context))

    /** 창에 보여 줄 오류 기록을 지웁니다. `crashlogs/` 사본은 그대로 남습니다. */
    fun clear(context: Context) {
        deleteQuietly(file(context))
    }

    /** 오류 기록이 놓이는 자리. */
    fun file(context: Context): File = File(context.filesDir, FILE_NAME)

    /** 지난 오류들의 사본이 모이는 폴더. */
    fun historyDir(context: Context): File = File(context.filesDir, HISTORY_DIR)

    // ---------------------------------------------------------------- 파일로 저장

    /**
     * 사용자가 `파일로 저장` 을 눌렀을 때: 폰의 Download/CleanShield 폴더에 텍스트 파일로 사본을
     * 냅니다. 갤러리·내 파일에서 찾아 메신저로 보낼 수 있습니다. 저장한 파일 이름, 못 하면 null.
     */
    fun export(context: Context, text: String, now: Long = System.currentTimeMillis()): String? {
        return try {
            val name = exportName(now)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/" + DOWNLOAD_FOLDER
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { output ->
                output.write(text.toByteArray(Charsets.UTF_8))
            }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            name
        } catch (t: Throwable) {
            Log.d(TAG, "오류 기록을 파일로 저장하지 못했습니다", t)
            null
        }
    }

    /** 공개 다운로드 폴더에 저장할 때 쓰는 파일 이름 (자동 저장·수동 저장이 같습니다, v2.3.4). */
    fun exportName(now: Long = System.currentTimeMillis()): String =
        "지니오류기록_" + fileTime(now) + ".txt"

    // ---------------------------------------------------------------- 마지막 동작 메모

    /**
     * "지금 위험한 일을 하는 중" 이라는 표시를 남깁니다. 네이티브 오류로 프로세스가 통째로 죽으면
     * 예외 처리기는 불리지 않지만, 이 메모는 디스크에 남아 다음 실행에서 단서가 됩니다.
     */
    fun step(context: Context, label: String) {
        try {
            val line = formatTime(System.currentTimeMillis()) + " · " + BuildConfig.VERSION_NAME + " · " + label
            writeFile(stepFile(context), line)
        } catch (t: Throwable) {
            Log.d(TAG, "마지막 동작을 적지 못했습니다", t)
        }
    }

    /** 남아 있는 마지막 동작 메모. 없으면 null. */
    fun peekStep(context: Context): String? = readFile(stepFile(context))

    /** 마지막 동작 메모를 지웁니다(일이 끝났거나 창을 닫았을 때). */
    fun clearStep(context: Context) {
        deleteQuietly(stepFile(context))
    }

    fun stepFile(context: Context): File = File(context.filesDir, STEP_FILE_NAME)

    // ---------------------------------------------------------------- 잔손질

    /** 밀리초를 `2026-11-30 23:20:11` 꼴로. 기기 시간대를 씁니다. */
    fun formatTime(now: Long): String = formatWith(TIME_PATTERN, now)

    /** 밀리초를 파일 이름에 쓸 수 있는 `20261130-232011` 꼴로. */
    fun fileTime(now: Long): String = formatWith(FILE_TIME_PATTERN, now)

    private fun formatWith(pattern: String, now: Long): String = try {
        SimpleDateFormat(pattern, Locale.KOREA).format(Date(now))
    } catch (t: Throwable) {
        now.toString()
    }

    private fun plainStackTrace(throwable: Throwable): String = try {
        val writer = StringWriter()
        PrintWriter(writer).use { throwable.printStackTrace(it) }
        writer.toString()
    } catch (t: Throwable) {
        ""
    }

    /** 오래된 사본을 지워 [HISTORY_KEEP] 개만 남깁니다. */
    private fun pruneHistory(dir: File) {
        try {
            val files = dir.listFiles { file -> file.isFile && file.name.endsWith(".txt") } ?: return
            if (files.size <= HISTORY_KEEP) return
            files.sortedByDescending { it.name }
                .drop(HISTORY_KEEP)
                .forEach { deleteQuietly(it) }
        } catch (t: Throwable) {
        }
    }

    /** 작은 파일 하나를 씁니다. 쓰다가 앱이 죽어도 예전 기록이 깨지지 않게 임시 파일을 거칩니다. */
    private fun writeFile(target: File, text: String) {
        try {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(target)) {
                // 이름 바꾸기가 안 되는 저장소도 있습니다. 그때는 곧바로 씁니다.
                target.writeText(text)
                tmp.delete()
            }
        } catch (t: Throwable) {
            Log.d(TAG, "기록 파일을 쓰지 못했습니다: " + target.name, t)
        }
    }

    private fun readFile(target: File): String? = try {
        if (!target.isFile) {
            null
        } else {
            target.readText().trim().ifEmpty { null }
        }
    } catch (t: Throwable) {
        null
    }

    private fun deleteQuietly(target: File) {
        try {
            if (target.exists()) target.delete()
        } catch (t: Throwable) {
        }
    }
}

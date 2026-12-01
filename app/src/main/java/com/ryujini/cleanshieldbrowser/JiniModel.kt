package com.ryujini.cleanshieldbrowser

import android.content.Context
import android.database.Cursor
import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 다섯 지니 앱이 함께 쓰는 온디바이스 AI 모델의 규격 (v2.2.3, 요구사항 3).
 *
 * 2026-12-01 사용자 결정으로 지니 앱 다섯(브라우저·장기·자막·포토·메모)의 공통 온디바이스
 * 모델을 **Qwen2.5-1.5B Instruct(약 1.6GB)** 하나로 통일했습니다. 요약 문장이 Gemma 1B 보다
 * 자연스럽기 때문입니다. 모델은 앱마다 따로 받지 않고, 한 앱이 받아 두면 같은 서명 키로 서명된
 * 다른 지니 앱이 [ModelShare] 로 그대로 넘겨받습니다(폰 용량 한 벌).
 *
 * 파일은 `filesDir/models/qwen2.5-1.5b-instruct-q8.task` 이고, [ModelShareProvider] 가 같은
 * 서명 키의 지니 앱에게 이 폴더를 열어 줍니다.
 */
object JiniModel {

    /** 모델 id (지니메모의 `model_id` 와 같은 규칙). */
    const val MODEL_ID = "qwen2.5-1.5b-instruct"

    /** 이 앱과 다른 지니 앱이 함께 쓰는 파일 이름. */
    const val FILE_NAME = "qwen2.5-1.5b-instruct-q8.task"

    /** 화면에 보여 줄 이름. */
    const val LABEL = "Qwen2.5-1.5B Instruct"

    /** 내려받기 전에 알려 줄 크기. */
    const val SIZE_LABEL = "약 1.6GB"

    /**
     * 기본 내려받기 주소 — LiteRT 용 Qwen2.5-1.5B Instruct (q8, 약 1.6GB).
     * `projects/jini-memo` 의 `ModelDownloader.DEFAULT_MODEL_URL` 과 같은 주소·같은 파일입니다.
     */
    const val DEFAULT_URL =
        "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/" +
            "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"

    /**
     * 이보다 작으면 "아직 다 받지 않은 파일"로 봅니다. 1.6GB 모델을 기준으로 잡되, 다른 지니 앱이
     * 나눠 주는 조금 작은 모델(예: Gemma 1B 555MB)도 쓸 수 있게 여유를 둡니다.
     */
    const val MIN_BYTES = 300L * 1024 * 1024

    const val USER_AGENT = "jini-browser-android"

    /** 크기를 사람이 읽는 말로. (예: 555MB, 1.6GB) */
    fun sizeText(bytes: Long): String = when {
        bytes <= 0L -> ""
        bytes >= 1_000_000_000L -> "%.1fGB".format(bytes / 1_000_000_000.0)
        bytes >= 1_000_000L -> "%dMB".format(bytes / 1_000_000L)
        bytes >= 1_000L -> "%dKB".format(bytes / 1_000L)
        else -> bytes.toString() + "B"
    }

    /** 설정 한 줄에 쓸 안내. */
    fun summary(ready: Boolean, sizeBytes: Long): String = when {
        ready && sizeText(sizeBytes).isNotEmpty() -> "모델 준비됨 · " + sizeText(sizeBytes)
        ready -> "모델 준비됨"
        else -> "모델 없음 · " + SIZE_LABEL + " 한 번만 받으면 다섯 앱이 함께 씁니다"
    }
}

/** 모델 한 벌의 상태. */
data class ModelState(
    val ready: Boolean,
    val fileName: String = JiniModel.FILE_NAME,
    val sizeBytes: Long = 0L,
    val source: String = ""
) {
    val sizeLabel: String get() = JiniModel.sizeText(sizeBytes)
    val summary: String get() = JiniModel.summary(ready, sizeBytes)

    companion object {
        val NONE = ModelState(ready = false)

        /** `/status` 커서 한 줄을 상태로. (시험에서도 그대로 씁니다.) */
        fun fromStatus(columns: List<String>, values: List<String?>, source: String = ""): ModelState {
            fun text(name: String): String {
                val i = columns.indexOf(name)
                return if (i >= 0 && i < values.size) values[i].orEmpty() else ""
            }
            val readyText = text("ready")
            return ModelState(
                ready = readyText == "1" || readyText.equals("true", ignoreCase = true),
                fileName = text("file_name").ifEmpty { JiniModel.FILE_NAME },
                sizeBytes = text("size_bytes").toLongOrNull() ?: 0L,
                source = source
            )
        }

        /** `/models` 목록 한 줄(`name, size, mime`)을 상태로. 모델 파일이 아니면 null. */
        fun fromListing(columns: List<String>, values: List<String?>, source: String = ""): ModelState? {
            fun text(name: String): String {
                val i = columns.indexOf(name)
                return if (i >= 0 && i < values.size) values[i].orEmpty() else ""
            }
            val name = text("name").substringAfterLast('/').trim()
            val size = text("size").toLongOrNull() ?: 0L
            if (name.isEmpty()) return null
            if (!ModelShare.looksLikeModel(name)) return null
            if (size < JiniModel.MIN_BYTES) return null
            return ModelState(ready = true, fileName = name, sizeBytes = size, source = source)
        }
    }
}

/**
 * 모델 파일 한 벌을 이 앱 저장소(`filesDir/models`)에 두고 관리합니다.
 *
 * 폴더([root])만 받는 생성자를 두어, 안드로이드 없이(단위 테스트에서 임시 폴더로) 그대로
 * 확인할 수 있습니다. 내려받는 동안에는 `.part` 파일에 쓰고, 끝까지 받은 뒤에만 제자리로
 * 옮기므로 받다 만 파일이 "모델 있음"으로 보이지 않습니다(기존 모델도 지켜집니다).
 */
class ModelStore(
    private val root: File,
    /** 이보다 작으면 "아직 다 받지 않은 파일"로 봅니다. 시험에서는 작게 잡습니다. */
    private val minBytes: Long = JiniModel.MIN_BYTES
) {

    constructor(context: Context) : this(ModelShareProvider.modelDir(context), JiniModel.MIN_BYTES)

    val dir: File get() = root
    val file: File get() = File(dir, JiniModel.FILE_NAME)
    private val partial: File get() = File(dir, JiniModel.FILE_NAME + ".part")

    fun state(source: String = "local", minBytes: Long = this.minBytes): ModelState {
        val f = file
        val ready = f.isFile && f.length() >= minBytes
        return ModelState(
            ready = ready,
            sizeBytes = if (f.isFile) f.length() else 0L,
            source = if (ready) source else ""
        )
    }

    fun ready(): Boolean = state().ready

    fun delete() {
        runCatching { file.delete() }
        runCatching { partial.delete() }
    }

    /** URL 에서 내려받아 모델 자리에 놓습니다. 도중에 실패하면 기존 모델은 그대로 둡니다. */
    fun download(url: String, onProgress: (Long, Long) -> Unit = { _, _ -> }): File {
        dir.mkdirs()
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", JiniModel.USER_AGENT)
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("모델 내려받기 실패(코드 " + code + ")")
            val total = conn.contentLengthLong
            conn.inputStream.use { input -> save(input, total, onProgress) }
            return file
        } finally {
            runCatching { conn.disconnect() }
            runCatching { partial.delete() }
        }
    }

    /** 다른 지니 앱(ContentProvider)이 건네준 통로에서 모델을 복사해 옵니다. */
    fun importFrom(
        input: InputStream,
        totalBytes: Long? = null,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): File {
        input.use { save(it, totalBytes ?: -1L, onProgress) }
        return file
    }

    private fun save(input: InputStream, total: Long, onProgress: (Long, Long) -> Unit) {
        dir.mkdirs()
        runCatching { partial.delete() }
        var done = 0L
        var lastReport = 0L
        var placed = false
        try {
            partial.outputStream().use { out ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    done += n
                    // 1.6GB 를 256KB 마다 알리면 알림이 너무 자주 그려지므로 3MB 마다 알립니다.
                    if (done - lastReport >= 3L * 1024 * 1024) {
                        lastReport = done
                        onProgress(done, total)
                    }
                }
            }
            onProgress(done, total)
            if (done < minBytes) {
                throw IOException("받은 모델이 너무 작습니다(" + (done / 1024) + "KB)")
            }
            if (total > 0 && done < total) {
                throw IOException(
                    "모델을 끝까지 받지 못했습니다(" + JiniModel.sizeText(done) + " / " + JiniModel.sizeText(total) + ")"
                )
            }
            if (file.exists()) file.delete()
            if (!partial.renameTo(file)) throw IOException("모델 파일을 저장하지 못했습니다")
            placed = true
        } finally {
            // 받다 만 파일은 남기지 않습니다(모델로 오해되지 않게).
            if (!placed) runCatching { partial.delete() }
        }
    }
}

/**
 * 같은 서명 키로 서명된 다른 지니 앱이 나눠 주는 모델을 찾아옵니다 (v2.2.3, 요구사항 3).
 *
 * 지니 앱 다섯의 약속([ModelShareProvider] 주석과 같습니다):
 *  - `/models` → `name, size, mime` 목록 (지니브라우저 창구 모양, 지니메모도 이 모양을 함께 엽니다)
 *  - `/status` → `model_id, file_name, size_bytes, ready` (지니메모·지니장기 창구 모양)
 *  - `/model/<파일 이름>` 또는 `/model` → 파일 그대로
 */
object ModelShare {

    const val AUTHORITY_SUFFIX = ".modelshare"
    const val PERMISSION = "com.ryujini.permission.JINI_MODEL_SHARE"

    /** 이 앱의 공유 주소. */
    const val SELF_AUTHORITY = "com.ryujini.cleanshieldbrowser" + AUTHORITY_SUFFIX

    data class ShareApp(val label: String, val authority: String)

    /** 기기의 지니 앱들과 그 공유 주소. 순서가 곧 "먼저 찾아볼 순서"입니다. */
    val SHARE_APPS: List<ShareApp> = listOf(
        ShareApp("지니브라우저", SELF_AUTHORITY),
        ShareApp("지니장기", "com.ryujini.jinijanggi" + AUTHORITY_SUFFIX),
        ShareApp("일영 한글자막", "com.ryujini.jakolivesubtitle" + AUTHORITY_SUFFIX),
        ShareApp("지니포토", "com.ryujini.jiniphoto" + AUTHORITY_SUFFIX),
        ShareApp("지니메모", "com.jinisoft.jinimemo" + AUTHORITY_SUFFIX),
        ShareApp("지니메모(옛 주소)", "com.ryujini.jinimemo" + AUTHORITY_SUFFIX)
    )

    /** 다섯 앱의 공유 주소(지니메모는 두 주소를 함께 엽니다). */
    val AUTHORITIES: List<String> = SHARE_APPS.map { it.authority }

    /** 지니 앱들이 모델 파일로 보는 확장자. */
    val MODEL_EXTENSIONS = setOf("task", "litertlm", "gguf", "ggml", "bin", "tflite", "onnx", "model")

    fun looksLikeModel(fileName: String): Boolean =
        fileName.substringAfterLast('.', "").lowercase() in MODEL_EXTENSIONS

    fun labelOf(authority: String?): String {
        val key = authority?.trim().orEmpty()
        return SHARE_APPS.firstOrNull { it.authority == key }?.label ?: key
    }

    /** 이 앱 자신의 주소인지. */
    fun isSelf(authority: String?): Boolean = authority == SELF_AUTHORITY

    /** 이 앱을 뺀, 물어볼 다른 지니 앱들. */
    fun peers(): List<ShareApp> = SHARE_APPS.filterNot { isSelf(it.authority) }

    fun modelsUri(authority: String): Uri = Uri.parse("content://" + authority + "/models")
    fun statusUri(authority: String): Uri = Uri.parse("content://" + authority + "/status")
    fun modelUri(authority: String, id: String? = null): Uri {
        val base = "content://" + authority + "/model"
        return Uri.parse(if (id.isNullOrBlank()) base else base + "?id=" + Uri.encode(id))
    }

    /** 파일 이름을 경로에 붙이는 모양(`/model/<파일 이름>`). 지니메모·지니브라우저가 이 모양을 읽습니다. */
    fun modelFileUri(authority: String, fileName: String): Uri {
        val base = Uri.parse("content://" + authority + "/model")
        return if (fileName.isBlank()) base else base.buildUpon().appendPath(fileName).build()
    }

    /**
     * 다른 지니 앱이 나눠 줄 모델을 찾습니다(이 앱은 뺍니다). 없으면 null.
     * 앱이 없거나 권한이 없으면 조용히 다음 앱으로 넘어갑니다(SecurityException·IllegalArgumentException).
     */
    fun findShared(context: Context): ModelState? {
        for (app in peers()) {
            val found = queryStatus(context, app.authority) ?: queryListing(context, app.authority)
            if (found != null && found.ready) return found.copy(source = app.authority)
        }
        return null
    }

    /** 그 주소의 `/status` 를 읽습니다. 없거나 권한이 없으면 null. */
    fun queryStatus(context: Context, authority: String): ModelState? = try {
        context.contentResolver.query(statusUri(authority), null, null, null, null)?.use { c ->
            if (!c.moveToFirst()) {
                ModelState(ready = false, source = authority)
            } else {
                ModelState.fromStatus(columnsOf(c), rowOf(c), authority)
            }
        }
    } catch (t: Throwable) {
        null
    }

    /** 그 주소의 `/models` 목록을 읽습니다. 가장 큰 모델 파일을 고릅니다. */
    fun queryListing(context: Context, authority: String): ModelState? = try {
        context.contentResolver.query(modelsUri(authority), null, null, null, null)?.use { c ->
            val columns = columnsOf(c)
            var best: ModelState? = null
            while (c.moveToNext()) {
                val candidate = ModelState.fromListing(columns, rowOf(c), authority) ?: continue
                val current = best
                if (current == null || candidate.sizeBytes > current.sizeBytes) best = candidate
            }
            best
        }
    } catch (t: Throwable) {
        null
    }

    /**
     * 다른 앱의 모델 파일을 이 앱 저장소로 복사합니다.
     * 창구 모양이 앱마다 달라 `/model/<파일 이름>` → `/model?id=` → `/model` 순서로 시도합니다.
     */
    fun import(
        context: Context,
        shared: ModelState,
        store: ModelStore,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): File {
        val authority = shared.source
        if (authority.isEmpty()) throw IOException("어느 앱의 모델인지 알 수 없습니다")
        val candidates = listOf(
            modelFileUri(authority, shared.fileName),
            modelUri(authority, shared.fileName),
            modelUri(authority, null)
        )
        var lastProblem: Throwable? = null
        for (uri in candidates) {
            try {
                val input = context.contentResolver.openInputStream(uri)
                if (input == null) continue
                return store.importFrom(input, shared.sizeBytes.takeIf { it > 0L }, onProgress)
            } catch (t: Throwable) {
                lastProblem = t
            }
        }
        throw IOException(
            "다른 지니 앱에서 모델을 가져오지 못했습니다: " +
                (lastProblem?.message ?: "열 수 있는 주소가 없습니다")
        )
    }

    private fun columnsOf(cursor: Cursor): List<String> =
        (0 until cursor.columnCount).map { cursor.getColumnName(it) }

    private fun rowOf(cursor: Cursor): List<String?> =
        (0 until cursor.columnCount).map { index ->
            try {
                cursor.getString(index)
            } catch (t: Throwable) {
                null
            }
        }
}

/**
 * 모델 내려받기 진행 상황을 화면(🛡 설정)과 전경 서비스가 나눠 보는 곳 (v2.2.3, 요구사항 3).
 *
 * 안드로이드 코루틴에 기대지 않고(이 앱은 코루틴을 쓰지 않습니다) 값과 듣는 이를 직접 들고 있습니다.
 * 서비스는 백그라운드 스레드에서 알리고, 화면은 [addListener] 로 받아 글자를 바꿉니다.
 */
object ModelDownloadBus {

    data class State(
        val running: Boolean = false,
        val label: String = "",
        val done: Long = 0L,
        val total: Long = 0L,
        val finishedMessage: String = "",
        val success: Boolean = false
    ) {
        /** 0~1 사이 진행률. 크기를 모르는 서버면 null. */
        val percent: Float?
            get() = if (total > 0L) (done.toDouble() / total).toFloat().coerceIn(0f, 1f) else null

        /** 알림에 그대로 쓰는 한 줄. */
        val text: String
            get() {
                if (!running) return finishedMessage
                val pct = percent
                val size = if (total > 0L) {
                    " (" + JiniModel.sizeText(done) + " / " + JiniModel.sizeText(total) + ")"
                } else if (done > 0L) {
                    " (" + JiniModel.sizeText(done) + ")"
                } else {
                    ""
                }
                return label + (if (pct != null) " " + Math.round(pct * 100) + "%" else "") + size
            }
    }

    @Volatile
    private var current = State()

    private val listeners = CopyOnWriteArrayList<(State) -> Unit>()

    fun state(): State = current

    fun isRunning(): Boolean = current.running

    fun addListener(listener: (State) -> Unit) {
        listeners.add(listener)
        try {
            listener(current)
        } catch (t: Throwable) {
        }
    }

    fun removeListener(listener: (State) -> Unit) {
        listeners.remove(listener)
    }

    fun start(label: String) {
        publish(State(running = true, label = label))
    }

    fun progress(label: String, done: Long, total: Long) {
        val now = current
        publish(now.copy(running = true, label = label, done = done, total = total))
    }

    fun finish(message: String, success: Boolean) {
        publish(State(running = false, finishedMessage = message, success = success))
    }

    /** 시험에서 다음 시험을 위해 비웁니다. */
    fun reset() {
        current = State()
        listeners.clear()
    }

    private fun publish(next: State) {
        current = next
        for (listener in listeners) {
            try {
                listener(next)
            } catch (t: Throwable) {
            }
        }
    }
}

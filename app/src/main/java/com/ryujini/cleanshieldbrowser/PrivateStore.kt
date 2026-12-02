package com.ryujini.cleanshieldbrowser

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 앱 비공개 보관함에 있는 파일 하나 (v2.1.8, 요구사항 2). */
data class PrivateFile(
    val name: String,
    val size: Long,
    val modified: Long,
    val file: File,
    /** 화면 녹화로 만든 파일이면 true (Recording 폴더). */
    val recording: Boolean,
    val mime: String
)

/**
 * 앱 비공개 보관함 (v2.1.8, 요구사항 2).
 *
 * v2.1.7 까지는 받은 파일이 공용 `Download/` 폴더(MediaStore.Downloads)에 놓여서, 삼성 갤러리나
 * '내 파일' 앱을 열면 그대로 보였습니다. v2.1.8 부터는 새로 받는 파일과 화면 녹화를 **처음부터**
 * 앱 전용 저장소에 넣습니다.
 *
 *  - 받은 파일 : `filesDir/archive/`
 *  - 화면 녹화 : `filesDir/archive/Recording/`
 *
 * `filesDir` 는 다른 앱이 읽을 수 없는 앱 전용 공간이라 갤러리·내 파일에 나타나지 않습니다.
 * (4자리 비밀번호로 잠근 `🔒 잠금 보관함`(`filesDir/locked`)과는 따로 둡니다. 잠금 보관함은
 * 비밀번호를 넣어야 열리지만, 이 보관함은 다운로드 탐색기에서 바로 보입니다.)
 *
 * 사용자가 원할 때만 [exportToPhone] 으로 파일 하나를 공용 `Download/CleanShield/` 폴더로
 * 내보내, 다른 앱에서도 쓸 수 있게 합니다.
 */
object PrivateStore {

    /** 화면 녹화 파일이 모이는 폴더 이름. 다운로드 탐색기에 이 이름 그대로 보입니다. */
    const val RECORDING = "Recording"

    private const val ROOT = "archive"
    private const val EXPORT_FOLDER = "CleanShield"

    // ------------------------------------------------------------- 위치

    /** 받은 파일이 놓이는 앱 비공개 폴더(filesDir/archive). */
    fun root(context: Context): File {
        val folder = File(context.filesDir, ROOT)
        // 폴더를 만들지 못하는 상황(저장 공간·권한)에서도 목록 화면이 죽지 않도록 합니다.
        try {
            if (!folder.exists()) folder.mkdirs()
        } catch (t: Throwable) {
        }
        return folder
    }

    /** 화면 녹화 파일이 놓이는 폴더(filesDir/archive/Recording). */
    fun recordingDir(context: Context): File {
        val folder = File(root(context), RECORDING)
        try {
            if (!folder.exists()) folder.mkdirs()
        } catch (t: Throwable) {
        }
        return folder
    }

    fun dirFor(context: Context, recording: Boolean): File =
        if (recording) recordingDir(context) else root(context)

    // ------------------------------------------------------------- 목록

    /** 받은 파일(녹화 제외). */
    fun listReceived(context: Context): List<PrivateFile> = filesIn(root(context), recording = false)

    /** 화면 녹화 파일. */
    fun listRecordings(context: Context): List<PrivateFile> =
        filesIn(recordingDir(context), recording = true)

    /** 보관함 전체(받은 파일 + 녹화). */
    fun list(context: Context): List<PrivateFile> =
        (listReceived(context) + listRecordings(context)).sortedByDescending { it.modified }

    private fun filesIn(dir: File, recording: Boolean): List<PrivateFile> {
        val names = try {
            if (!dir.isDirectory) return emptyList()
            dir.listFiles() ?: return emptyList()
        } catch (t: Throwable) {
            return emptyList()
        }
        val out = ArrayList<PrivateFile>()
        for (file in names) {
            try {
                if (!file.isFile) continue
                if (file.name.startsWith(".")) continue
                // 녹화가 아직 쓰는 중인 임시 파일(.tmp)은 목록에서 뺍니다.
                if (file.name.endsWith(".tmp", ignoreCase = true)) continue
                out.add(
                    PrivateFile(
                        name = file.name,
                        size = file.length(),
                        modified = file.lastModified(),
                        file = file,
                        recording = recording,
                        mime = mimeOf(file.name)
                    )
                )
            } catch (t: Throwable) {
                // 읽을 수 없는 파일 하나 때문에 목록 전체가 비면 안 됩니다.
            }
        }
        return out.sortedByDescending { it.modified }
    }

    /** 다운로드 탐색기·재생 창이 쓰는 모양([DownloadedFile])으로 바꿔 줍니다. */
    fun asDownloaded(context: Context, item: PrivateFile): DownloadedFile? {
        if (!item.file.exists()) return null
        // 다른 앱에 넘길 때는 content:// 가 필요하지만, 그 통로를 못 쓰는 상황에서도
        // 목록에서 파일이 사라지면 안 되므로 파일 주소로 대신합니다.
        val uri = try {
            FileProvider.getUriForFile(context, context.packageName + ".files", item.file)
        } catch (t: Throwable) {
            Uri.fromFile(item.file)
        }
        return DownloadedFile(
            name = item.name,
            size = item.size,
            modified = item.modified,
            uri = uri,
            path = item.file.absolutePath,
            inMediaStore = false,
            mime = item.mime,
            private = true,
            recording = item.recording
        )
    }

    // ------------------------------------------------------------- 저장

    /** 같은 이름이 있으면 "이름 (2).확장자" 처럼 번호를 붙입니다. */
    fun uniqueName(dir: File, name: String): String {
        val clean = cleanFileName(name)
        if (!File(dir, clean).exists()) return clean
        val base = clean.substringBeforeLast('.', clean)
        val ext = if (clean.contains('.')) "." + clean.substringAfterLast('.') else ""
        var index = 2
        while (index < 1000) {
            val candidate = base + " (" + index + ")" + ext
            if (!File(dir, candidate).exists()) return candidate
            index++
        }
        return clean
    }

    /** 파일 이름으로 쓸 수 없게 만드는 문자를 없앱니다. */
    fun cleanFileName(name: String): String {
        val trimmed = name.trim().replace('/', '_').replace('\\', '_')
        val safe = trimmed.ifBlank { "file_" + System.currentTimeMillis() }
        return if (safe.length > 120) safe.take(120) else safe
    }

    /**
     * 이미 만들어 둔 파일 하나를 보관함으로 옮깁니다(받은 파일 저장).
     * 옮기지 못하면 복사로 한 번 더 시도합니다.
     */
    fun importFile(context: Context, source: File, name: String, recording: Boolean = false): String? {
        val dir = dirFor(context, recording)
        val target = uniqueName(dir, name)
        val destination = File(dir, target)
        val moved = try {
            source.renameTo(destination)
        } catch (t: Throwable) {
            false
        }
        if (!moved) {
            val copied = try {
                source.inputStream().use { input ->
                    destination.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
                }
                true
            } catch (t: Throwable) {
                false
            }
            if (!copied) {
                try {
                    destination.delete()
                } catch (t: Throwable) {
                }
                return null
            }
            try {
                source.delete()
            } catch (t: Throwable) {
            }
        }
        if (destination.length() <= 0L) return null
        return target
    }

    // ------------------------------------------------------------- 영상 아닌 파일 → 공용 Download

    /**
     * v2.3.0 (요구사항 9): 영상이 아닌 파일(음원·압축·문서·이미지 등)을 폰의 **공용 Download 폴더**에
     * 바로 저장합니다. 폰의 '내 파일'·음악 앱에서 바로 보이고, 앱 다운로드 탐색기에서도 보입니다.
     *
     * 저장에 성공하면 화면에 보일 이름을, 실패하면 null 을 돌려줍니다.
     */
    fun saveToPublicDownloads(context: Context, source: File, name: String, mime: String): String? {
        val type = mime.ifBlank { mimeOf(name).ifBlank { "application/octet-stream" } }
        val target = uniquePublicName(context, name)
        var inserted: Uri? = null
        val ok = try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, target)
                put(MediaStore.MediaColumns.MIME_TYPE, type)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            inserted = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            val uri = inserted ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { input -> input.copyTo(out, 64 * 1024) }
            }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            context.contentResolver.update(uri, done, null, null)
            true
        } catch (t: Throwable) {
            false
        }
        if (!ok) {
            try {
                inserted?.let { context.contentResolver.delete(it, null, null) }
            } catch (t: Throwable) {
            }
            try {
                source.delete()
            } catch (t: Throwable) {
            }
            return null
        }
        // 앱 탐색기에서도 볼 수 있도록 사본을 보관함에 남겨 둡니다.
        try {
            importFile(context, source, target, recording = false)
        } catch (t: Throwable) {
        }
        try {
            source.delete()
        } catch (t: Throwable) {
        }
        return target
    }

    /** 같은 이름이 공용 Download 에 있으면 `이름 (2).확장자` 로 피합니다. */
    private fun uniquePublicName(context: Context, name: String): String {
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        var candidate = name
        var n = 2
        while (n < 50 && publicNameExists(context, candidate)) {
            candidate = base + " (" + n + ")" + if (ext.isBlank()) "" else "." + ext
            n++
        }
        return candidate
    }

    private fun publicNameExists(context: Context, name: String): Boolean {
        return try {
            val projection = arrayOf(MediaStore.MediaColumns._ID)
            val selection = MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " +
                MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?"
            val args = arrayOf(name, Environment.DIRECTORY_DOWNLOADS + "%")
            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null
            )?.use { cursor -> cursor.count > 0 } ?: false
        } catch (t: Throwable) {
            false
        }
    }

    /** 화면 녹화가 쓸 빈 파일 이름(지니녹화_20261130_213700.mp4). */
    fun recordingName(now: Long = System.currentTimeMillis()): String {
        val stamp = try {
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.KOREA).format(Date(now))
        } catch (t: Throwable) {
            now.toString()
        }
        return "지니녹화_" + stamp + ".mp4"
    }

    /** 녹화가 쓸 빈 파일. 같은 이름이 있으면 뒤에 번호를 붙입니다. */
    fun newRecordingFile(context: Context, name: String = recordingName()): File {
        val dir = recordingDir(context)
        return File(dir, uniqueName(dir, name))
    }

    // ------------------------------------------------------------- 열기·내보내기

    /**
     * 보관함 파일 하나를 폰의 공용 `Download/CleanShield/` 폴더로 **내보냅니다**
     * (v2.1.8, 요구사항 2 — `📤 폰으로 내보내기`). 내보낸 사본은 갤러리·내 파일에서도 보입니다.
     * 보관함의 원본은 그대로 둡니다.
     */
    fun exportToPhone(context: Context, item: PrivateFile): Uri? {
        val mime = item.mime.ifBlank { "application/octet-stream" }
        val uri = try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, item.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/" + EXPORT_FOLDER
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val inserted = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (inserted != null) {
                context.contentResolver.openOutputStream(inserted)?.use { out ->
                    item.file.inputStream().use { input -> input.copyTo(out, 64 * 1024) }
                }
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                context.contentResolver.update(inserted, done, null, null)
                // 사본이 온전히 쓰였는지 확인합니다. 크기가 다르면 항목을 지우고 직접 복사로
                // 내려갑니다 (읽지 못하는 빈 항목을 갤러리에 남기지 않기 위해서입니다).
                val copiedSize = try {
                    context.contentResolver.openInputStream(inserted)?.use { stream ->
                        stream.copyTo(java.io.ByteArrayOutputStream()).toLong()
                    } ?: -1L
                } catch (t: Throwable) {
                    -1L
                }
                if (copiedSize != item.file.length()) {
                    try {
                        context.contentResolver.delete(inserted, null, null)
                    } catch (t: Throwable) {
                    }
                    null
                } else {
                    inserted
                }
            } else {
                null
            }
        } catch (t: Throwable) {
            null
        }
        if (uri != null) return uri
        // MediaStore 가 막히는 기기에서는 Download/CleanShield 에 직접 복사합니다.
        return try {
            val folder = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                EXPORT_FOLDER
            )
            if (!folder.exists()) folder.mkdirs()
            val target = File(folder, item.name)
            item.file.inputStream().use { input ->
                target.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
            }
            Uri.fromFile(target)
        } catch (t: Throwable) {
            null
        }
    }

    // ------------------------------------------------------------- 지우기·이름

    fun delete(item: PrivateFile): Boolean {
        return try {
            item.file.delete()
        } catch (t: Throwable) {
            false
        }
    }

    /** 보관함 파일의 이름을 바꿉니다. 같은 이름이 있으면 번호를 붙입니다. */
    fun rename(context: Context, item: PrivateFile, newName: String): String? {
        val wanted = cleanFileName(newName)
        if (wanted.isBlank()) return null
        if (wanted == item.name) return item.name
        val dir = item.file.parentFile ?: return null
        val target = uniqueName(dir, wanted)
        val destination = File(dir, target)
        return try {
            if (item.file.renameTo(destination)) target else null
        } catch (t: Throwable) {
            null
        }
    }

    /** 보관함 파일 하나를 폰의 공용 Download/CleanShield 로 내보냅니다 (v2.1.8, 요구사항 2). */
    fun export(context: Context, file: DownloadedFile): Uri? {
        val path = file.path ?: return null
        val item = PrivateFile(
            name = file.name,
            size = file.size,
            modified = file.modified,
            file = File(path),
            recording = file.recording,
            mime = file.mime.ifBlank { mimeOf(file.name) }
        )
        return exportToPhone(context, item)
    }

    fun mimeOf(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext.isBlank()) return ""
        val known = try {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        } catch (t: Throwable) {
            null
        }
        if (!known.isNullOrBlank()) return known
        return when (ext) {
            "ts" -> "video/mp2t"
            "mkv" -> "video/x-matroska"
            "m3u8" -> "application/vnd.apple.mpegurl"
            "apk" -> "application/vnd.android.package-archive"
            else -> ""
        }
    }
}

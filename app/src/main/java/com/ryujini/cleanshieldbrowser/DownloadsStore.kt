package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One file shown in the browser's own download list. */
data class DownloadedFile(
    val name: String,
    val size: Long,
    val modified: Long,
    val uri: Uri,
    val path: String?,
    val inMediaStore: Boolean,
    val mime: String,
    /** v2.1.8: 앱 비공개 보관함(filesDir/archive)에 있는 파일이면 true — `📤 폰으로 내보내기` 가 붙습니다. */
    val private: Boolean = false,
    /** v2.1.8: 화면 녹화 파일(보관함의 Recording 폴더)이면 true. */
    val recording: Boolean = false
)

/**
 * 다운로드 목록 (v1.5.0).
 *
 * 예전에는 "다운로드 폴더 열기"가 안드로이드 파일 앱을 띄웠습니다. 이제는 앱 안에서 목록을
 * 만들어 바로 열고·공유하고·지울 수 있습니다. 파일이 실제로 놓이는 곳이 두 군데라서 둘 다
 * 읽습니다.
 *
 * 1. MediaStore.Downloads : DownloadManager 와 HLS 저장(DownloadService)이 남긴 항목.
 *    앱이 직접 만든 파일은 권한 없이도 보이고, 그 밖의 항목은 안드로이드가 허용하는 만큼만 보입니다.
 * 2. Download 폴더의 실제 파일 : Download 바로 아래, 그리고 예전 버전이 쓰던 CleanShield 와
 *    새 이름의 JiniBrowser 폴더. 기존에 받아 둔 파일이 목록에서 사라지지 않게 하기 위해서입니다.
 * 3. 앱 비공개 보관함 : v2.1.8 부터 새로 받은 파일이 놓이는 `filesDir/archive`
 *    ([PrivateStore]). 갤러리·내 파일에는 보이지 않습니다.
 *
 * 같은 파일이 여러 곳에서 잡히므로 이름+크기로 한 번만 남깁니다.
 */
object DownloadsStore {

    /** 앱이 따로 만들어 쓰는 하위 폴더. Download 바로 아래 파일도 함께 봅니다. */
    private val FOLDER_NAMES = listOf("CleanShield", "JiniBrowser")

    fun list(context: Context): List<DownloadedFile> {
        val out = ArrayList<DownloadedFile>()
        val seen = HashSet<String>()

        fun add(file: DownloadedFile) {
            val key = file.name.lowercase() + "|" + file.size
            if (seen.add(key)) out.add(file)
        }

        // v2.1.8 (요구사항 2): 새로 받은 파일은 앱 비공개 보관함에 있습니다. 녹화 파일은
        // 다운로드 탐색기의 🔴 Recording 폴더에서 따로 보여 주므로 여기서는 뺍니다.
        try {
            PrivateStore.listReceived(context).forEach { item ->
                PrivateStore.asDownloaded(context, item)?.let { add(it) }
            }
        } catch (t: Throwable) {
        }

        try {
            queryMediaStore(context).forEach { add(it) }
        } catch (t: Throwable) {
            // 권한이 없거나 기기가 막은 경우: 아래 파일 탐색으로 대신합니다.
        }

        try {
            val root = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            filesIn(root).forEach { file -> fileEntry(context, file)?.let { add(it) } }
            for (name in FOLDER_NAMES) {
                filesIn(File(root, name)).forEach { file -> fileEntry(context, file)?.let { add(it) } }
            }
        } catch (t: Throwable) {
            // 저장소를 읽을 수 없는 경우: 이미 모은 목록을 그대로 씁니다.
        }

        return out.sortedByDescending { it.modified }
    }

    private fun queryMediaStore(context: Context): List<DownloadedFile> {
        val found = ArrayList<DownloadedFile>()
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DISPLAY_NAME,
            MediaStore.Downloads.SIZE,
            MediaStore.Downloads.DATE_MODIFIED,
            MediaStore.Downloads.MIME_TYPE,
            MediaStore.Downloads.RELATIVE_PATH
        )
        val cursor = try {
            context.contentResolver.query(
                collection,
                projection,
                null,
                null,
                MediaStore.Downloads.DATE_MODIFIED + " DESC"
            )
        } catch (t: Throwable) {
            null
        } ?: return found

        cursor.use { c ->
            val idCol = c.getColumnIndex(MediaStore.Downloads._ID)
            val nameCol = c.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
            val sizeCol = c.getColumnIndex(MediaStore.Downloads.SIZE)
            val dateCol = c.getColumnIndex(MediaStore.Downloads.DATE_MODIFIED)
            val mimeCol = c.getColumnIndex(MediaStore.Downloads.MIME_TYPE)
            val pathCol = c.getColumnIndex(MediaStore.Downloads.RELATIVE_PATH)
            while (c.moveToNext()) {
                val id = if (idCol >= 0) c.getLong(idCol) else -1L
                val name = if (nameCol >= 0) c.getString(nameCol) ?: "" else ""
                if (id < 0 || name.isBlank()) continue
                val relative = if (pathCol >= 0) c.getString(pathCol) ?: "" else ""
                // 숨김 표시 파일과 다른 앱의 임시 파일은 목록에서 뺍니다.
                if (name.startsWith(".")) continue
                val size = if (sizeCol >= 0) c.getLong(sizeCol) else 0L
                val modified = (if (dateCol >= 0) c.getLong(dateCol) else 0L) * 1000L
                val mime = if (mimeCol >= 0) c.getString(mimeCol) ?: "" else ""
                val uri = ContentUris.withAppendedId(collection, id)
                val path = if (relative.isBlank()) null else {
                    File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        relative
                    ).let { File(it, name).absolutePath }
                }
                found.add(
                    DownloadedFile(
                        name = name,
                        size = size,
                        modified = modified,
                        uri = uri,
                        path = path,
                        inMediaStore = true,
                        mime = mime
                    )
                )
            }
        }
        return found
    }

    private fun filesIn(dir: File?): List<File> {
        if (dir == null) return emptyList()
        return try {
            if (!dir.isDirectory) return emptyList()
            (dir.listFiles() ?: return emptyList())
                .filter { it.isFile && !it.name.startsWith(".") }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private fun fileEntry(context: Context, file: File): DownloadedFile? {
        val uri = try {
            FileProvider.getUriForFile(context, context.packageName + ".files", file)
        } catch (t: Throwable) {
            return null
        }
        return DownloadedFile(
            name = file.name,
            size = try {
                file.length()
            } catch (t: Throwable) {
                0L
            },
            modified = try {
                file.lastModified()
            } catch (t: Throwable) {
                0L
            },
            uri = uri,
            path = file.absolutePath,
            inMediaStore = false,
            mime = ""
        )
    }

    /** 파일에 맞는 MIME. 모르면 "* / *" 로 두어 열 수 있는 앱 목록이라도 뜨게 합니다. */
    fun mimeOf(file: DownloadedFile): String {
        if (file.mime.isNotBlank()) return file.mime
        val ext = file.name.substringAfterLast('.', "").lowercase()
        if (ext.isBlank()) return "*/*"
        val fromMap = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        if (!fromMap.isNullOrBlank()) return fromMap
        return when (ext) {
            "ts" -> "video/mp2t"
            "mkv" -> "video/x-matroska"
            "m3u8" -> "application/vnd.apple.mpegurl"
            "apk" -> "application/vnd.android.package-archive"
            else -> "*/*"
        }
    }

    fun open(activity: Activity, file: DownloadedFile): Boolean {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(file.uri, mimeOf(file))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return try {
            activity.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (t: Throwable) {
            false
        }
    }

    fun share(activity: Activity, file: DownloadedFile): Boolean {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeOf(file)
            putExtra(Intent.EXTRA_STREAM, file.uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return try {
            activity.startActivity(Intent.createChooser(send, "공유"))
            true
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * 지우기. MediaStore 항목은 MediaStore 로, 폴더 파일은 File 로 지웁니다. 둘 다 실패하면
     * (다른 앱이 만든 파일 등) false 를 돌려주고 화면에서 시스템 파일 앱을 안내합니다.
     */
    fun delete(context: Context, file: DownloadedFile): Boolean {
        var removed = false
        if (file.inMediaStore) {
            try {
                if (context.contentResolver.delete(file.uri, null, null) > 0) removed = true
            } catch (t: Throwable) {
                // 소유자가 아니면 여기서 막힙니다. 아래 File 삭제를 한 번 더 시도합니다.
            }
        }
        val path = file.path
        if (path != null) {
            try {
                val target = File(path)
                if (target.exists() && target.delete()) removed = true
            } catch (t: Throwable) {
            }
        }
        return removed
    }

    /**
     * 이름 바꾸기 (v2.0.0, 요청 12).
     *
     * 새 이름에 확장자가 없으면 원래 확장자를 붙입니다.
     *  - 앱이 만든 MediaStore 항목: DISPLAY_NAME 만 바꿉니다(파일 내용은 그대로).
     *  - Download 폴더의 실제 파일: 같은 폴더 안에서 File.renameTo.
     * 다른 앱이 만든 파일은 안드로이드가 막습니다(RecoverableSecurityException). 그때는 false 를
     * 돌려주고 화면에서 시스템 파일 앱을 안내합니다.
     */
    fun rename(context: Context, file: DownloadedFile, newName: String): Boolean {
        val target = withExtension(file.name, newName)
        if (target.isBlank()) return false
        if (target == file.name) return true
        if (file.inMediaStore) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, target)
                }
                if (context.contentResolver.update(file.uri, values, null, null) > 0) return true
            } catch (t: Throwable) {
                // RecoverableSecurityException: 다른 앱이 만든 파일이라 바꿀 수 없습니다.
            }
        }
        val path = file.path
        if (path != null) {
            try {
                val source = File(path)
                val destination = File(source.parentFile, target)
                if (!destination.exists() && source.renameTo(destination)) {
                    // MediaStore 에도 같은 항목이 있으면 이름을 맞춰 둡니다.
                    if (file.inMediaStore) {
                        try {
                            val values = ContentValues().apply {
                                put(MediaStore.MediaColumns.DISPLAY_NAME, target)
                            }
                            context.contentResolver.update(file.uri, values, null, null)
                        } catch (t: Throwable) {
                        }
                    }
                    return true
                }
            } catch (t: Throwable) {
            }
        }
        return false
    }

    /** 새 이름에 확장자가 없으면 원래 파일의 확장자를 붙입니다 (요청 12). */
    fun withExtension(oldName: String, newName: String): String {
        val clean = newName.trim().replace("/", "_").replace("\\", "_").trim()
        if (clean.isBlank()) return ""
        val oldExt = if (oldName.contains('.')) oldName.substringAfterLast('.') else ""
        if (clean.contains('.') || oldExt.isBlank()) return clean
        return clean + "." + oldExt
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "크기 알 수 없음"
        val kb = bytes / 1024.0
        if (kb < 1) return "$bytes B"
        if (kb < 1024) return String.format(Locale.KOREA, "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.KOREA, "%.1f MB", mb)
        return String.format(Locale.KOREA, "%.2f GB", mb / 1024.0)
    }

    fun formatDate(millis: Long): String {
        if (millis <= 0) return ""
        return try {
            SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.KOREA).format(Date(millis))
        } catch (t: Throwable) {
            ""
        }
    }

    /** 저장소 권한을 물어야 하는지 (Android 12 이하에서만 해당). */
    fun needsLegacyPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT > 32) return false
        return context.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }
}

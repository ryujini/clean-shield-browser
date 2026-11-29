package com.ryujini.cleanshieldbrowser

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

/** 앱 안에 잠가 둔 파일 하나 (v1.6.0). */
data class LockedFile(
    val name: String,
    val size: Long,
    val modified: Long,
    val mime: String,
    val addedAt: Long
)

/** 잠그기 결과. publicRemaining 이 비어 있지 않으면 '내 파일'에 원본이 아직 남아 있다는 뜻입니다. */
data class LockOutcome(
    val ok: Boolean,
    val name: String,
    val publicRemaining: List<Uri>,
    val note: String
)

/**
 * 다운로드 목록의 4자리 비밀번호 잠금 (v1.6.0).
 *
 * 잠근 파일은 앱 전용 저장소(filesDir/locked)로 옮기고 공개 Download 폴더의 사본과
 * MediaStore 항목을 지웁니다. 그래서 삼성 '내 파일'이나 갤러리에는 나타나지 않고,
 * 지니브라우저의 다운로드 목록에만 🔒 표시로 남습니다. 잠금을 풀면 다시
 * Download/CleanShield 폴더로 옮겨 다른 앱에서도 보이게 합니다.
 *
 * 비밀번호는 4자리 숫자이고, 기기 안에 SHA-256(난수 + 비밀번호)으로만 저장합니다.
 */
object LockedStore {

    private const val PREFS = "clean_shield"
    private const val PIN_HASH = "lock_pin_hash"
    private const val PIN_SALT = "lock_pin_salt"
    private const val LIST_KEY = "locked_files"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ------------------------------------------------------------- PIN

    fun hasPin(context: Context): Boolean =
        !prefs(context).getString(PIN_HASH, null).isNullOrBlank()

    fun setPin(context: Context, pin: String) {
        val salt = prefs(context).getString(PIN_SALT, null) ?: newSalt()
        prefs(context).edit()
            .putString(PIN_SALT, salt)
            .putString(PIN_HASH, hash(salt, pin))
            .apply()
    }

    fun checkPin(context: Context, pin: String): Boolean {
        val salt = prefs(context).getString(PIN_SALT, null) ?: return false
        val saved = prefs(context).getString(PIN_HASH, null) ?: return false
        if (saved.isBlank()) return false
        return saved == hash(salt, pin)
    }

    private fun newSalt(): String {
        val bytes = ByteArray(16)
        try {
            SecureRandom().nextBytes(bytes)
        } catch (t: Throwable) {
            val fallback = (System.currentTimeMillis().toString() + Math.random()).toByteArray()
            return fallback.joinToString("") { String.format("%02x", it) }
        }
        return bytes.joinToString("") { String.format("%02x", it) }
    }

    private fun hash(salt: String, pin: String): String {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = digest.digest(("jini:" + salt + ":" + pin).toByteArray(Charsets.UTF_8))
            bytes.joinToString("") { String.format("%02x", it) }
        } catch (t: Throwable) {
            ""
        }
    }

    // ------------------------------------------------------------- storage

    fun dir(context: Context): File {
        val folder = File(context.filesDir, "locked")
        if (!folder.exists()) folder.mkdirs()
        return folder
    }

    fun fileFor(context: Context, name: String): File = File(dir(context), name)

    fun list(context: Context): List<LockedFile> {
        val out = ArrayList<LockedFile>()
        val array = try {
            JSONArray(prefs(context).getString(LIST_KEY, "[]") ?: "[]")
        } catch (t: Throwable) {
            JSONArray()
        }
        for (i in 0 until array.length()) {
            val entry = array.optJSONObject(i) ?: continue
            val name = entry.optString("name")
            if (name.isBlank()) continue
            // 목록만 남고 파일이 사라진 경우(앱 데이터 정리 등)는 보여 주지 않습니다.
            if (!fileFor(context, name).exists()) continue
            out.add(
                LockedFile(
                    name = name,
                    size = entry.optLong("size", 0L),
                    modified = entry.optLong("modified", 0L),
                    mime = entry.optString("mime"),
                    addedAt = entry.optLong("added", 0L)
                )
            )
        }
        return out.sortedByDescending { it.addedAt }
    }

    fun isLocked(context: Context, name: String): Boolean =
        list(context).any { it.name == name }

    private fun save(context: Context, items: List<LockedFile>) {
        val array = JSONArray()
        for (item in items) {
            array.put(JSONObject().apply {
                put("name", item.name)
                put("size", item.size)
                put("modified", item.modified)
                put("mime", item.mime)
                put("added", item.addedAt)
            })
        }
        prefs(context).edit().putString(LIST_KEY, array.toString()).apply()
    }

    // ------------------------------------------------------------- lock / unlock

    /**
     * 공개 폴더의 파일을 앱 전용 저장소로 옮기고 공개 사본을 지웁니다.
     * 지우기가 안드로이드 확인을 기다려야 하면 [LockOutcome.publicRemaining] 에 그 주소를 담습니다.
     */
    fun lock(context: Context, file: DownloadedFile): LockOutcome {
        val target = uniqueName(context, file.name)
        val destination = fileFor(context, target)

        val copied = try {
            val input = if (file.inMediaStore) {
                context.contentResolver.openInputStream(file.uri)
            } else {
                val path = file.path
                if (path != null) File(path).inputStream() else context.contentResolver.openInputStream(file.uri)
            }
            if (input == null) false else {
                input.use { source ->
                    destination.outputStream().use { out -> source.copyTo(out, 64 * 1024) }
                }
                true
            }
        } catch (t: Throwable) {
            false
        }

        if (!copied || destination.length() <= 0L) {
            try {
                destination.delete()
            } catch (t: Throwable) {
            }
            return LockOutcome(false, file.name, emptyList(), "파일을 옮기지 못했어요")
        }

        val remaining = deletePublic(context, file)

        val items = list(context) + LockedFile(
            name = target,
            size = destination.length(),
            modified = file.modified,
            mime = DownloadsStore.mimeOf(file),
            addedAt = System.currentTimeMillis()
        )
        save(context, items)

        val note = if (remaining.isEmpty()) "" else "원본이 '내 파일'에 아직 남아 있어요"
        return LockOutcome(true, target, remaining, note)
    }

    /** 잠긴 파일을 다시 Download/CleanShield 로 내보내고 잠금 목록에서 뺍니다. */
    fun unlock(context: Context, item: LockedFile): Boolean {
        val source = fileFor(context, item.name)
        if (!source.exists()) {
            remove(context, item.name)
            return false
        }
        val published = publish(context, item)
        if (published == null) return false
        try {
            source.delete()
        } catch (t: Throwable) {
        }
        remove(context, item.name)
        return true
    }

    fun delete(context: Context, item: LockedFile): Boolean {
        var removed = false
        try {
            if (fileFor(context, item.name).delete()) removed = true
        } catch (t: Throwable) {
        }
        remove(context, item.name)
        return removed
    }

    /**
     * 잠근 파일의 이름 바꾸기 (v2.0.0, 요청 12).
     * 앱 안(filesDir/locked)의 파일 이름과 목록에 적힌 이름을 함께 바꿉니다.
     * 새 이름에 확장자가 없으면 원래 확장자를 붙이고, 같은 이름이 있으면 뒤에 번호를 붙입니다.
     */
    fun rename(context: Context, item: LockedFile, newName: String): String? {
        val wanted = DownloadsStore.withExtension(item.name, newName)
        if (wanted.isBlank()) return null
        if (wanted == item.name) return item.name
        val source = fileFor(context, item.name)
        if (!source.exists()) return null
        val target = uniqueName(context, wanted)
        val destination = fileFor(context, target)
        var moved = false
        try {
            moved = source.renameTo(destination)
        } catch (t: Throwable) {
            moved = false
        }
        if (!moved) {
            // 다른 파일 시스템 상황에 대비해 복사 뒤 지우기로 한 번 더 시도합니다.
            try {
                source.inputStream().use { input ->
                    destination.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
                }
                source.delete()
                moved = true
            } catch (t: Throwable) {
                moved = false
            }
        }
        if (!moved) return null
        val items = list(context).map {
            if (it.name == item.name) it.copy(name = target, size = destination.length()) else it
        }
        save(context, items)
        return target
    }

    private fun remove(context: Context, name: String) {
        val rest = list(context).filter { it.name != name }
        save(context, rest)
    }

    /** 잠긴 파일을 열거나 공유할 수 있도록 다운로드 목록과 같은 모양으로 바꿔 줍니다. */
    fun asDownloadedFile(context: Context, item: LockedFile): DownloadedFile? {
        val file = fileFor(context, item.name)
        if (!file.exists()) return null
        val uri = try {
            FileProvider.getUriForFile(context, context.packageName + ".files", file)
        } catch (t: Throwable) {
            return null
        }
        return DownloadedFile(
            name = item.name,
            size = file.length(),
            modified = if (item.modified > 0) item.modified else file.lastModified(),
            uri = uri,
            path = file.absolutePath,
            inMediaStore = false,
            mime = item.mime
        )
    }

    /**
     * 공개 파일 지우기. 앱이 만든 파일은 바로 지워지지만, DownloadManager 가 만든 파일처럼
     * 소유자가 다른 항목은 안드로이드가 사용자 확인을 요구합니다. 그때는 그 주소를 돌려줍니다.
     */
    private fun deletePublic(context: Context, file: DownloadedFile): List<Uri> {
        var blocked = false
        if (file.inMediaStore) {
            try {
                val rows = context.contentResolver.delete(file.uri, null, null)
                if (rows <= 0) blocked = true
            } catch (t: Throwable) {
                blocked = true
            }
        }
        val path = file.path
        if (path != null) {
            try {
                val target = File(path)
                if (target.exists() && !target.delete()) blocked = true
            } catch (t: Throwable) {
                blocked = true
            }
        }
        val remaining = ArrayList<Uri>()
        if (file.inMediaStore && exists(context, file.uri)) remaining.add(file.uri)
        if (!file.inMediaStore && path != null && File(path).exists() && blocked) remaining.add(file.uri)
        return remaining
    }

    private fun exists(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)
                ?.use { it.count > 0 } ?: false
        } catch (t: Throwable) {
            false
        }
    }

    /** 확인을 받은 뒤 한 번 더 지워 봅니다. 그래도 남으면 false. */
    fun retryDelete(context: Context, uris: List<Uri>): Boolean {
        var allGone = true
        for (uri in uris) {
            try {
                context.contentResolver.delete(uri, null, null)
            } catch (t: Throwable) {
            }
            if (exists(context, uri)) allGone = false
        }
        return allGone
    }

    private fun uniqueName(context: Context, name: String): String {
        val base = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var candidate = name
        var index = 2
        while (fileFor(context, candidate).exists()) {
            candidate = base + " (" + index + ")" + ext
            index++
            if (index > 999) break
        }
        return candidate
    }

    /** 공개 Download/CleanShield 폴더로 내보냅니다. 실패하면 옛 방식(파일 복사)도 시도합니다. */
    private fun publish(context: Context, item: LockedFile): Uri? {
        val source = fileFor(context, item.name)
        val mime = item.mime.ifBlank { "application/octet-stream" }
        val uri = try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, item.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/CleanShield"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val inserted = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (inserted != null) {
                context.contentResolver.openOutputStream(inserted)?.use { out ->
                    source.inputStream().use { input -> input.copyTo(out, 64 * 1024) }
                }
                val done = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                context.contentResolver.update(inserted, done, null, null)
            }
            inserted
        } catch (t: Throwable) {
            null
        }
        if (uri != null) return uri
        return try {
            val folder = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "CleanShield"
            )
            if (!folder.exists()) folder.mkdirs()
            val target = File(folder, item.name)
            source.inputStream().use { input ->
                target.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
            }
            Uri.fromFile(target)
        } catch (t: Throwable) {
            null
        }
    }
}

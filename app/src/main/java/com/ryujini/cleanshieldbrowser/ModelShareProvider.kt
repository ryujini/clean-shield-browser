package com.ryujini.cleanshieldbrowser

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * 지니 앱끼리 모델을 나눠 쓰는 통로 (v2.2.2, 요구사항 0).
 *
 * 지니 AI 허브 앱을 따로 두지 않고, 네 앱(지니브라우저·지니장기·일영 한글자막·지니포토)이
 * **서로 모델 공급원**이 됩니다. 이 앱도 자기 모델 폴더(`filesDir/models`)를 같은 서명 키로
 * 서명된 다른 지니 앱에 열어 줍니다.
 *
 * 약속(네 앱이 같은 모양으로 맞춥니다):
 *  - authority : `com.ryujini.cleanshieldbrowser.modelshare`
 *  - 목록      : `content://…modelshare/models` → 열 `name`, `size`, `mime`
 *  - 읽기      : `content://…modelshare/model/<파일 이름>` → [openFile] 로 파일 그대로
 *
 * 보호: 매니페스트의 `android:permission="com.ryujini.permission.JINI_MODEL_SHARE"` —
 * `protectionLevel="signature"` 라서 공통 서명 키(`jini-apps-release.p12`)로 서명된 지니 앱만
 * 읽을 수 있습니다. 다른 키로 서명한 앱·일반 앱은 안드로이드가 여기까지 오지 못하게 막습니다.
 * (밖으로 내보내는 것은 이 폴더의 모델 파일뿐이고, 사용자의 기록·다운로드 보관함과는 무관합니다.)
 */
class ModelShareProvider : ContentProvider() {

    companion object {
        const val AUTHORITY = "com.ryujini.cleanshieldbrowser.modelshare"

        /** 모델을 둔느 폴더 이름 (앱 전용 저장소 안). */
        const val MODEL_DIR = "models"

        const val PATH_MODELS = "models"
        const val PATH_MODEL = "model"

        const val COLUMN_NAME = "name"
        const val COLUMN_SIZE = "size"
        const val COLUMN_MIME = "mime"

        /** 모델로 볼 파일 확장자. 여기 없는 파일은 목록에 올리지 않습니다. */
        private val MODEL_EXTENSIONS = setOf(
            "gguf", "ggml", "bin", "task", "tflite", "onnx", "model"
        )

        /** 다른 지니 앱이 물어볼 수 있는 목록 주소. */
        fun modelsUri(): Uri = Uri.parse("content://$AUTHORITY/$PATH_MODELS")

        /** 한 모델 파일의 주소. */
        fun modelUri(name: String): Uri =
            Uri.parse("content://$AUTHORITY/$PATH_MODEL").buildUpon()
                .appendPath(name)
                .build()

        /** 이 앱의 모델 폴더 (없으면 만듭니다). */
        fun modelDir(context: Context): File {
            val dir = File(context.filesDir, MODEL_DIR)
            if (!dir.isDirectory) {
                try {
                    dir.mkdirs()
                } catch (t: Throwable) {
                }
            }
            return dir
        }

        /** 지금 나눠 줄 수 있는 모델 파일 목록 (이름 순). */
        fun listModels(context: Context): List<File> {
            val dir = modelDir(context)
            val files = try {
                dir.listFiles() ?: return emptyList()
            } catch (t: Throwable) {
                return emptyList()
            }
            return files
                .filter { it.isFile && it.length() > 0L }
                .filter { it.name.substringAfterLast('.', "").lowercase() in MODEL_EXTENSIONS }
                .sortedBy { it.name.lowercase() }
        }

        /** 파일 이름으로 MIME 을 고릅니다(모르면 octet-stream). */
        fun mimeOf(name: String): String {
            return when (name.substringAfterLast('.', "").lowercase()) {
                "gguf", "ggml", "bin", "model" -> "application/octet-stream"
                "task" -> "application/x-tflite-task"
                "tflite" -> "application/x-tflite"
                "onnx" -> "application/onnx"
                else -> "application/octet-stream"
            }
        }

        /**
         * 다른 지니 앱에게 물어볼 때 쓰는 목록 (이 앱의 통로도 같은 규칙입니다).
         * 지금은 이 앱이 모델을 쓰지 않으므로 부르는 곳은 없지만, 다음 판에서 모델을 쓰는
         * 기능이 붙을 때 그대로 쓰라고 남겨 둡니다.
         */
        fun peerAuthorities(): List<String> = listOf(
            "com.ryujini.cleanshieldbrowser.modelshare",
            "com.ryujini.jinijanggi.modelshare",
            "com.ryujini.jakolivesubtitle.modelshare",
            "com.ryujini.jiniphoto.modelshare"
        )
    }

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val context = context ?: return null
        if (uri.pathSegments.firstOrNull() != PATH_MODELS) return null
        val columns: Array<out String> = projection?.takeIf { it.isNotEmpty() }
            ?: arrayOf(COLUMN_NAME, COLUMN_SIZE, COLUMN_MIME)
        val cursor = MatrixCursor(columns)
        for (file in listModels(context)) {
            val row = arrayOfNulls<Any>(columns.size)
            for ((index, column) in columns.withIndex()) {
                row[index] = when (column) {
                    COLUMN_NAME -> file.name
                    COLUMN_SIZE -> file.length()
                    COLUMN_MIME -> mimeOf(file.name)
                    else -> null
                }
            }
            cursor.addRow(row)
        }
        return cursor
    }

    override fun getType(uri: Uri): String? {
        return when (uri.pathSegments.firstOrNull()) {
            PATH_MODELS -> "vnd.android.cursor.dir/vnd.ryujini.model"
            PATH_MODEL -> {
                val name = uri.pathSegments.getOrNull(1) ?: return null
                mimeOf(name)
            }
            else -> null
        }
    }

    /**
     * 모델 파일을 그대로 건네줍니다. `..` 같은 이름으로 모델 폴더 밖을 읽으려 하면 거절합니다.
     */
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("읽기만 됩니다: $mode")
        val context = context ?: throw FileNotFoundException("provider is not ready")
        if (uri.pathSegments.firstOrNull() != PATH_MODEL) {
            throw FileNotFoundException("모델 주소가 아닙니다: $uri")
        }
        val name = uri.pathSegments.getOrNull(1) ?: throw FileNotFoundException("이름이 없습니다")
        if (name.contains('/') || name.contains('\\') || name.contains("..")) {
            throw FileNotFoundException("허용되지 않는 이름입니다")
        }
        // 목록에 있는 파일만 내줍니다(숨김 파일·다른 확장자 차단).
        val target = listModels(context).firstOrNull { it.name == name }
            ?: throw FileNotFoundException("그런 모델이 없습니다: $name")
        return ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        throw UnsupportedOperationException("모델 공유 통로는 읽기만 됩니다")
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        throw UnsupportedOperationException("모델 공유 통로는 읽기만 됩니다")
    }

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int {
        throw UnsupportedOperationException("모델 공유 통로는 읽기만 됩니다")
    }
}

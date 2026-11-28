package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.widget.Toast

/**
 * One tap from the browser to the phone's Downloads folder (v1.3.0).
 *
 * Android has no single intent that every phone answers for "open the Downloads folder", so
 * the three routes that cover most devices are tried in order and the user only sees a plain
 * explanation when none of them answers:
 *
 * 1. `DownloadManager.ACTION_VIEW_DOWNLOADS` - what the system Files/Downloads app listens for
 *    on most phones (Samsung 내 파일, Pixel Files, ...).
 * 2. The Storage Access Framework document URI for `primary:Download`, which file managers
 *    that browse DocumentsUI answer.
 * 3. A plain folder mime type on the Download directory, for file managers that only know
 *    `resource/folder`.
 */
object DownloadsFolder {

    fun open(activity: Activity): Boolean {
        if (launch(activity, Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))) return true
        if (launch(activity, documentIntent())) return true
        if (launch(activity, folderIntent())) return true
        Toast.makeText(
            activity,
            "다운로드 폴더를 여는 앱을 찾지 못했어요. 기본 '내 파일' 앱에서 Download 폴더를 열어 주세요.",
            Toast.LENGTH_LONG
        ).show()
        return false
    }

    private fun documentIntent(): Intent {
        val uri = Uri.parse(
            "content://com.android.externalstorage.documents/document/primary%3A" +
                Environment.DIRECTORY_DOWNLOADS
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun folderIntent(): Intent {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.fromFile(dir), "resource/folder")
        }
    }

    private fun launch(activity: Activity, intent: Intent): Boolean {
        return try {
            activity.startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
    }
}

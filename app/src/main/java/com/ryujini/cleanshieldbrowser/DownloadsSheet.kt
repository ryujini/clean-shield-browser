package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * 앱 안 다운로드 목록 화면 (v1.5.0).
 *
 * 시스템 파일 앱을 띄우는 대신, 받아 둔 파일을 앱 안에서 바로 보여 줍니다. 각 줄에서
 * 열기(줄을 누름)·공유·삭제가 되고, 아래쪽에 "시스템 파일 앱으로 열기"를 남겨 두어
 * 혹시 목록에 안 잡히는 파일이 있어도 찾아갈 길을 막지 않습니다.
 */
class DownloadsSheet(private val activity: Activity) {

    private val accent = 0xFF4F8EF7.toInt()
    private val ink = 0xFF1B2130.toInt()
    private val inkSoft = 0xFF6C7684.toInt()
    private val muted = 0xFF98A1AE.toInt()

    private lateinit var dialog: AlertDialog
    private lateinit var listBox: LinearLayout
    private lateinit var countLabel: TextView
    private var files: List<DownloadedFile> = emptyList()

    fun show() {
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }

        countLabel = TextView(activity).apply {
            text = ""
            textSize = 12f
            setTextColor(inkSoft)
            setPadding(dp(20), dp(12), dp(20), dp(6))
        }
        body.addView(countLabel)

        listBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        body.addView(listBox)

        val footer = TextView(activity).apply {
            text = "🗂 시스템 파일 앱으로 열기"
            textSize = 13f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(accent)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { DownloadsFolder.open(activity) }
        }
        body.addView(footer)

        val scroll = ScrollView(activity).apply { addView(body) }

        dialog = AlertDialog.Builder(activity)
            .setTitle("⬇ 다운로드 목록")
            .setView(scroll)
            .setNegativeButton("닫기", null)
            .create()
        dialog.show()

        // 목록이 길어도 한눈에 보이도록 화면의 80% 높이를 씁니다.
        try {
            val metrics = activity.resources.displayMetrics
            dialog.window?.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (metrics.heightPixels * 0.8f).toInt()
            )
        } catch (t: Throwable) {
        }

        reload()
    }

    private fun reload() {
        files = try {
            DownloadsStore.list(activity)
        } catch (t: Throwable) {
            emptyList()
        }
        listBox.removeAllViews()
        countLabel.text = if (files.isEmpty()) {
            "Download 폴더에서 받은 파일을 여기서 바로 열 수 있어요."
        } else {
            "파일 " + files.size + "개 · 줄을 누르면 열립니다"
        }

        if (files.isEmpty()) {
            listBox.addView(TextView(activity).apply {
                text = "아직 받아 둔 파일이 없어요.\n영상을 내려받으면 이 목록에 나타납니다."
                textSize = 13f
                setTextColor(inkSoft)
                setPadding(dp(20), dp(16), dp(20), dp(18))
            })
            return
        }

        for (file in files) {
            if (listBox.childCount > 0) listBox.addView(divider())
            listBox.addView(row(file))
        }
    }

    private fun row(file: DownloadedFile): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(11), dp(10), dp(11))
        }

        val texts = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(TextView(activity).apply {
            text = file.name
            textSize = 13.5f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(ink)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        val when_ = DownloadsStore.formatDate(file.modified)
        texts.addView(TextView(activity).apply {
            text = DownloadsStore.formatSize(file.size) + (if (when_.isBlank()) "" else " · " + when_)
            textSize = 11.5f
            setTextColor(inkSoft)
        })

        val share = TextView(activity).apply {
            text = "공유"
            textSize = 12f
            setTextColor(accent)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener {
                if (!DownloadsStore.share(activity, file)) toast("공유할 앱을 찾지 못했어요")
            }
        }
        val remove = TextView(activity).apply {
            text = "✕"
            textSize = 15f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(6), dp(8))
            setOnClickListener { confirmDelete(file) }
        }

        row.addView(texts)
        row.addView(share)
        row.addView(remove)
        row.setOnClickListener { openFile(file) }
        return row
    }

    private fun openFile(file: DownloadedFile) {
        if (DownloadsStore.open(activity, file)) return
        AlertDialog.Builder(activity)
            .setTitle(file.name)
            .setMessage("이 형식을 열 수 있는 앱을 찾지 못했어요.\n공유로 다른 앱에 보내거나, 시스템 파일 앱에서 열어 보세요.")
            .setPositiveButton("공유") { _, _ ->
                if (!DownloadsStore.share(activity, file)) toast("공유할 앱을 찾지 못했어요")
            }
            .setNeutralButton("시스템 파일 앱") { _, _ -> DownloadsFolder.open(activity) }
            .setNegativeButton("닫기", null)
            .show()
    }

    private fun confirmDelete(file: DownloadedFile) {
        AlertDialog.Builder(activity)
            .setTitle("파일 삭제")
            .setMessage(file.name + "\n\n이 파일을 지울까요? 되돌릴 수 없어요.")
            .setPositiveButton("삭제") { _, _ ->
                if (DownloadsStore.delete(activity, file)) {
                    toast("지웠어요")
                    reload()
                } else {
                    AlertDialog.Builder(activity)
                        .setTitle("지우지 못했어요")
                        .setMessage("다른 앱이 만든 파일이라 앱 안에서 지울 수 없어요.\n시스템 파일 앱에서 직접 지워 주세요.")
                        .setPositiveButton("시스템 파일 앱") { _, _ -> DownloadsFolder.open(activity) }
                        .setNegativeButton("닫기", null)
                        .show()
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun divider(): View = View(activity).apply {
        setBackgroundColor(0xFFEDF0F4.toInt())
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
    }

    private fun toast(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            activity.resources.displayMetrics
        ).toInt()
    }
}

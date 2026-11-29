package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * 앱 안 다운로드 목록 (v1.5.0 → v1.6.0).
 *
 * 받아 둔 파일을 앱 안에서 바로 열고·공유하고·지웁니다. v1.6.0 에서는 줄을 길게 누르면
 * 4자리 비밀번호로 잠그거나 풀 수 있고, 잠근 파일은 🔒 표시와 함께 이 목록에만 보입니다
 * (공개 Download 폴더에서 빼서 '내 파일'·갤러리에는 나타나지 않습니다).
 */
class DownloadsSheet(
    private val activity: Activity,
    private val onNeedsDeleteApproval: (List<Uri>) -> Unit = {}
) {

    private var dialog: AlertDialog? = null
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var listBox: LinearLayout
    private lateinit var countLabel: TextView
    private var files: List<DownloadedFile> = emptyList()
    private var locked: List<LockedFile> = emptyList()

    fun show() {
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

        countLabel = TextView(activity).apply {
            text = ""
            textSize = 12f
            setTextColor(Skin.muted(activity))
            setPadding(Skin.dp(activity, 2), 0, Skin.dp(activity, 2), Skin.dp(activity, 8))
        }
        body.addView(countLabel)

        listBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        body.addView(listBox)

        val footer = TextView(activity).apply {
            text = "🗂 시스템 파일 앱으로 열기"
            textSize = 13f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Skin.ACCENT)
            gravity = Gravity.CENTER
            setPadding(Skin.dp(activity, 10), Skin.dp(activity, 14), Skin.dp(activity, 10), Skin.dp(activity, 6))
            setOnClickListener { DownloadsFolder.open(activity) }
        }
        body.addView(footer)

        dialog = Dialogs.show(
            activity = activity,
            title = "⬇ 다운로드 목록",
            content = body,
            buttons = listOf(DlgButton("닫기")),
            maxHeightFraction = 0.78f
        )
        reload()
    }

    fun dismiss() {
        try {
            dialog?.dismiss()
        } catch (t: Throwable) {
        }
        dialog = null
    }

    fun reload() {
        files = try {
            DownloadsStore.list(activity)
        } catch (t: Throwable) {
            emptyList()
        }
        locked = try {
            LockedStore.list(activity)
        } catch (t: Throwable) {
            emptyList()
        }
        listBox.removeAllViews()
        val total = files.size + locked.size
        countLabel.text = if (total == 0) {
            "Download 폴더에서 받은 파일을 여기서 바로 열 수 있어요."
        } else {
            "파일 " + total + "개 · 누르면 열기, 길게 누르면 잠금·이름 바꾸기·삭제"
        }

        if (total == 0) {
            listBox.addView(TextView(activity).apply {
                text = "아직 받아 둔 파일이 없어요.\n영상을 내려받으면 이 목록에 나타납니다."
                textSize = 13f
                setTextColor(Skin.muted(activity))
                setPadding(Skin.dp(activity, 2), Skin.dp(activity, 6), Skin.dp(activity, 2), Skin.dp(activity, 10))
            })
            return
        }

        for (item in locked) {
            if (listBox.childCount > 0) listBox.addView(divider())
            listBox.addView(lockedRow(item))
        }
        for (file in files) {
            if (listBox.childCount > 0) listBox.addView(divider())
            listBox.addView(publicRow(file))
        }
        // 잠그기·삭제 뒤에 새로 만든 줄에도 고른 글꼴·글자 크기를 다시 입힙니다.
        Skin.skin(listBox)
    }

    // ------------------------------------------------------------- rows

    private fun publicRow(file: DownloadedFile): View {
        val row = rowShell(file.name, false, subtitleOf(file))
        row.setOnClickListener { openPublic(file) }
        row.setOnLongClickListener {
            menuForPublic(file)
            true
        }
        return row
    }

    private fun lockedRow(item: LockedFile): View {
        val row = rowShell(item.name, true, subtitleOf(item))
        row.setOnClickListener { openLocked(item) }
        row.setOnLongClickListener {
            menuForLocked(item)
            true
        }
        return row
    }

    private fun rowShell(name: String, isLocked: Boolean, subtitle: String): LinearLayout {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Skin.dp(activity, 2), Skin.dp(activity, 11), Skin.dp(activity, 2), Skin.dp(activity, 11))
            isClickable = true
        }
        val texts = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(TextView(activity).apply {
            text = (if (isLocked) "🔒 " else "") + name
            textSize = 13.5f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Skin.text(activity))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        texts.addView(TextView(activity).apply {
            text = subtitle
            textSize = 11.5f
            setTextColor(Skin.muted(activity))
        })
        val more = TextView(activity).apply {
            text = "⋯"
            textSize = 17f
            setTextColor(Skin.muted(activity))
            gravity = Gravity.CENTER
            setPadding(Skin.dp(activity, 10), Skin.dp(activity, 4), Skin.dp(activity, 8), Skin.dp(activity, 4))
        }
        row.addView(texts)
        row.addView(more)
        return row
    }

    private fun subtitleOf(file: DownloadedFile): String {
        val when_ = DownloadsStore.formatDate(file.modified)
        return DownloadsStore.formatSize(file.size) + (if (when_.isBlank()) "" else " · " + when_)
    }

    private fun subtitleOf(item: LockedFile): String {
        val when_ = DownloadsStore.formatDate(if (item.modified > 0) item.modified else item.addedAt)
        return DownloadsStore.formatSize(item.size) + (if (when_.isBlank()) "" else " · " + when_) +
            " · 비밀번호 잠김"
    }

    // ------------------------------------------------------------- actions

    private fun openPublic(file: DownloadedFile) {
        // v2.0.0 (요청 6): 영상 파일은 폰의 다른 앱 대신 지니브라우저 안 재생 창에서 엽니다.
        // v2.1.0: 확장자를 몰라도 .ts·.avi 처럼 파일이 video/* 로 잡혔으면 앱 안에서 재생합니다.
        if (VideoPlayerDialog.isVideoFile(file.name) ||
            file.mime.startsWith("video/", ignoreCase = true)
        ) {
            openVideo(file.name, file.uri)
            return
        }
        // v1.9.0: 설치 권한(REQUEST_INSTALL_PACKAGES)을 뺐으므로 앱이 APK 를 직접 설치 화면으로
        // 넘길 수 없습니다. 폰의 기본 파일 앱(다운로드 폴더)에서 눌러 설치하도록 안내합니다.
        if (file.name.endsWith(".apk", true)) {
            showApkGuide(file.name)
            return
        }
        if (DownloadsStore.open(activity, file)) return
        Dialogs.show(
            activity,
            file.name,
            null,
            listOf(
                DlgButton("공유") { sharePublic(file) },
                DlgButton("닫기")
            ),
            "이 형식을 열 수 있는 앱을 찾지 못했어요.\n공유로 다른 앱에 보내거나, 시스템 파일 앱에서 열어 보세요."
        )
    }

    /** 앱 안 재생 창을 엽니다 (v2.0.0, 요청 6). */
    private fun openVideo(name: String, uri: Uri) {
        try {
            // v2.1.3: 재생 창은 이제 Activity 화면 위에 직접 얹히므로, 뒤에 떠 있는
            // 다운로드 목록 창(다른 창)이 영상을 가리지 않도록 먼저 닫습니다.
            try {
                dialog?.dismiss()
            } catch (t: Throwable) {
            }
            VideoPlayerDialog(activity, name, uri).show()
        } catch (t: Throwable) {
            toast("영상을 열지 못했어요")
        }
    }

    /** APK 는 앱 안에서 설치하지 않고, 폰의 기본 설치 화면으로 안내합니다 (v1.9.0). */
    private fun showApkGuide(name: String) {
        Dialogs.show(
            activity,
            name,
            null,
            listOf(
                DlgButton("다운로드 폴더 열기", DlgButton.Role.PRIMARY) { DownloadsFolder.open(activity) },
                DlgButton("닫기")
            ),
            "앱 설치 권한을 뺐기 때문에 지니브라우저가 APK 를 바로 설치하지 않습니다.\n" +
                "다운로드 폴더나 완료 알림에서 이 파일을 누르면 폰의 기본 설치 화면이 열립니다."
        )
    }

    private fun sharePublic(file: DownloadedFile) {
        if (!DownloadsStore.share(activity, file)) toast("공유할 앱을 찾지 못했어요")
    }

    private fun menuForPublic(file: DownloadedFile) {
        var menu: AlertDialog? = null
        val items = listOf(
            "🔒 4자리 비밀번호로 잠금" to { lockFile(file) },
            "📂 열기" to { openPublic(file) },
            "📤 공유" to { sharePublic(file) },
            "✏️ 이름 바꾸기" to { renamePublic(file) },
            "🗑️ 삭제" to { confirmDeletePublic(file) }
        )
        menu = actionMenu(file.name, items) { menu?.dismiss() }
    }

    private fun menuForLocked(item: LockedFile) {
        var menu: AlertDialog? = null
        val items = listOf(
            "🔓 잠금 해제" to { unlockFile(item) },
            "📂 비밀번호 입력하고 열기" to { openLocked(item) },
            "📤 비밀번호 입력하고 공유" to { shareLocked(item) },
            "✏️ 이름 바꾸기" to { renameLocked(item) },
            "🗑️ 삭제" to { confirmDeleteLocked(item) }
        )
        menu = actionMenu(item.name, items) { menu?.dismiss() }
    }

    // ------------------------------------------------------------- rename (v2.0.0)

    /** 공개 파일 이름 바꾸기 (요청 12). 다른 앱이 만든 파일은 안드로이드가 막습니다. */
    private fun renamePublic(file: DownloadedFile) {
        askRename(file.name) { name ->
            if (DownloadsStore.rename(activity, file, name)) {
                toast("이름을 바꿨어요")
                reload()
            } else {
                Dialogs.note(
                    activity,
                    "이름을 바꾸지 못했어요",
                    "다른 앱이 만든 파일이라 지니브라우저가 이름을 바꿀 수 없어요.\n" +
                        "폰의 시스템 파일 앱에서 직접 바꿔 주세요."
                )
            }
        }
    }

    /** 잠근 파일 이름 바꾸기 (요청 12). 앱 안 파일과 잠금 목록을 함께 바꿉니다. */
    private fun renameLocked(item: LockedFile) {
        askRename(item.name) { name ->
            val changed = LockedStore.rename(activity, item, name)
            if (changed != null) {
                toast("이름을 바꿨어요")
                reload()
            } else {
                toast("이름을 바꾸지 못했어요")
            }
        }
    }

    /** 새 이름을 받는 작은 입력창. 확장자를 빼면 알려 주고 원래 것을 붙입니다. */
    private fun askRename(currentName: String, onApply: (String) -> Unit) {
        val input = EditText(activity).apply {
            setText(currentName)
            textSize = 15f
            setTextColor(Skin.text(activity))
            setHintTextColor(Skin.muted(activity))
            setSingleLine(true)
            background = Skin.stroked(Skin.pill(activity), Skin.divider(activity), 14, activity)
            setPadding(
                Skin.dp(activity, 12), Skin.dp(activity, 11),
                Skin.dp(activity, 12), Skin.dp(activity, 11)
            )
        }
        try {
            val base = currentName.substringBeforeLast('.', currentName)
            input.setSelection(0, base.length)
        } catch (t: Throwable) {
        }
        val dialog = Dialogs.show(
            activity,
            "✏️ 이름 바꾸기",
            input,
            listOf(
                DlgButton("바꾸기", DlgButton.Role.PRIMARY) {
                    val name = input.text?.toString()?.trim() ?: ""
                    if (name.isBlank()) toast("새 이름을 넣어 주세요") else onApply(name)
                },
                DlgButton("취소")
            ),
            "확장자(.mp4 등)를 빼면 원래 것을 붙입니다.\n지금 이름: " + currentName
        )
        focusInput(input, dialog)
    }

    /** 줄을 길게 눌렀을 때 뜨는 동작 목록. 알약 버튼 대신 줄 목록으로 보여 줍니다. */
    private fun actionMenu(
        title: String,
        items: List<Pair<String, () -> Unit>>,
        dismissMenu: () -> Unit
    ): AlertDialog {
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        for ((index, item) in items.withIndex()) {
            if (index > 0) box.addView(divider())
            val row = TextView(activity).apply {
                text = item.first
                textSize = 14f
                setTextColor(Skin.text(activity))
                setPadding(Skin.dp(activity, 4), Skin.dp(activity, 13), Skin.dp(activity, 4), Skin.dp(activity, 13))
                isClickable = true
                setOnClickListener {
                    dismissMenu()
                    item.second()
                }
            }
            box.addView(row)
        }
        return Dialogs.show(
            activity,
            title,
            box,
            listOf(DlgButton("닫기")),
            maxHeightFraction = 0.6f
        )
    }

    private fun confirmDeletePublic(file: DownloadedFile) {
        Dialogs.show(
            activity,
            "파일 삭제",
            null,
            listOf(
                DlgButton("삭제", DlgButton.Role.DANGER) {
                    if (DownloadsStore.delete(activity, file)) {
                        toast("지웠어요")
                        reload()
                    } else {
                        Dialogs.note(
                            activity,
                            "지우지 못했어요",
                            "다른 앱이 만든 파일이라 앱 안에서 지울 수 없어요.\n시스템 파일 앱에서 직접 지워 주세요."
                        )
                    }
                },
                DlgButton("취소")
            ),
            file.name + "\n\n이 파일을 지울까요? 되돌릴 수 없어요."
        )
    }

    private fun confirmDeleteLocked(item: LockedFile) {
        askPin("🗑️ 삭제", item.name) {
            if (LockedStore.delete(activity, item)) {
                toast("지웠어요")
                reload()
            } else {
                toast("지우지 못했어요")
            }
        }
    }

    // ------------------------------------------------------------- lock / unlock

    private fun lockFile(file: DownloadedFile) {
        if (!LockedStore.hasPin(activity)) {
            setPinFlow { doLock(file) }
            return
        }
        doLock(file)
    }

    /**
     * 잠그기는 파일을 앱 안으로 복사하는 일이라 몇백 MB짜리 영상에서는 시간이 걸립니다.
     * 화면이 멈추지 않도록 다른 스레드에서 하고, 끝난 뒤에만 화면을 새로 그립니다.
     */
    private fun doLock(file: DownloadedFile) {
        toast("잠그는 중…")
        Thread {
            val outcome = try {
                LockedStore.lock(activity, file)
            } catch (t: Throwable) {
                null
            }
            ui.post {
                if (outcome == null || !outcome.ok) {
                    toast(if (outcome == null) "잠그지 못했어요" else outcome.note.ifBlank { "잠그지 못했어요" })
                    return@post
                }
                reload()
                if (outcome.publicRemaining.isEmpty()) {
                    toast("잠갔어요. '내 파일'과 갤러리에서는 사라집니다")
                } else {
                    toast("앱 안에 잠갔어요. 원본을 지우려면 안드로이드 확인이 필요해요")
                    onNeedsDeleteApproval(outcome.publicRemaining)
                }
            }
        }.start()
    }

    private fun unlockFile(item: LockedFile) {
        askPin("🔓 잠금 해제", item.name) {
            toast("푸는 중…")
            Thread {
                val ok = try {
                    LockedStore.unlock(activity, item)
                } catch (t: Throwable) {
                    false
                }
                ui.post {
                    if (ok) {
                        toast("잠금을 풀었어요. Download/CleanShield 폴더에 저장했어요")
                        reload()
                    } else {
                        toast("잠금을 풀지 못했어요")
                    }
                }
            }.start()
        }
    }

    private fun openLocked(item: LockedFile) {
        askPin("📂 열기", item.name) {
            val file = LockedStore.asDownloadedFile(activity, item)
            if (file == null) {
                toast("파일을 찾지 못했어요")
                reload()
                return@askPin
            }
            // v2.0.0 (요청 6): 잠근 영상도 Download 폴더로 옮기지 않고 바로 앱 안에서 재생합니다.
            // v2.1.0: .ts·.avi 처럼 video/* 로 잡힌 파일도 앱 안 재생 창으로 엽니다.
            if (VideoPlayerDialog.isVideoFile(item.name) ||
                item.mime.startsWith("video/", ignoreCase = true)
            ) {
                openVideo(item.name, file.uri)
                return@askPin
            }
            if (!DownloadsStore.open(activity, file)) {
                Dialogs.show(
                    activity,
                    item.name,
                    null,
                    listOf(
                        DlgButton("공유") { sharePublic(file) },
                        DlgButton("닫기")
                    ),
                    "이 형식을 열 수 있는 앱을 찾지 못했어요.\n공유로 다른 앱에 보내 보세요."
                )
            }
        }
    }

    private fun shareLocked(item: LockedFile) {
        askPin("📤 공유", item.name) {
            val file = LockedStore.asDownloadedFile(activity, item)
            if (file == null) toast("파일을 찾지 못했어요") else sharePublic(file)
        }
    }

    // ------------------------------------------------------------- PIN

    /** 4자리 비밀번호를 물어보고, 맞으면 action 을 부릅니다. */
    private fun askPin(title: String, subtitle: String, action: () -> Unit) {
        val input = pinField()
        val dialog = Dialogs.show(
            activity,
            title,
            input,
            listOf(
                DlgButton("확인", DlgButton.Role.PRIMARY) {
                    val pin = input.text?.toString()?.trim() ?: ""
                    if (pin.length != 4) {
                        toast("4자리 숫자를 넣어 주세요")
                    } else if (LockedStore.checkPin(activity, pin)) {
                        action()
                    } else {
                        toast("비밀번호가 맞지 않아요")
                    }
                },
                DlgButton("취소")
            ),
            subtitle + "\n\n4자리 비밀번호를 입력해 주세요."
        )
        focusInput(input, dialog)
    }

    /** 아직 비밀번호가 없을 때: 새로 정하고 한 번 더 확인합니다. */
    private fun setPinFlow(then: () -> Unit) {
        val first = pinField()
        val firstDialog = Dialogs.show(
            activity,
            "🔒 비밀번호 정하기",
            first,
            listOf(
                DlgButton("다음", DlgButton.Role.PRIMARY) { confirmPinOnce(first.text?.toString(), then) },
                DlgButton("취소")
            ),
            "잠근 파일을 열 때 쓸 4자리 숫자를 정해 주세요.\n잊어버리면 잠근 파일을 열 수 없어요."
        )
        focusInput(first, firstDialog)
    }

    /** 새로 정한 비밀번호를 한 번 더 받아 저장하고 원래 하려던 일을 이어 갑니다. */
    private fun confirmPinOnce(value: String?, then: () -> Unit) {
        val pin = value?.trim() ?: ""
        if (pin.length != 4) {
            toast("4자리 숫자를 넣어 주세요")
            return
        }
        val again = pinField()
        val secondDialog = Dialogs.show(
            activity,
            "🔒 한 번 더 입력",
            again,
            listOf(
                DlgButton("저장", DlgButton.Role.PRIMARY) {
                    val confirm = again.text?.toString()?.trim() ?: ""
                    if (confirm != pin) {
                        toast("두 번 입력한 숫자가 달라요")
                    } else {
                        LockedStore.setPin(activity, pin)
                        toast("비밀번호를 정했어요")
                        then()
                    }
                },
                DlgButton("취소")
            ),
            "같은 숫자를 한 번 더 넣어 주세요."
        )
        focusInput(again, secondDialog)
    }

    private fun pinField(): EditText {
        val input = EditText(activity)
        input.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        input.filters = arrayOf(InputFilter.LengthFilter(4))
        input.textSize = 20f
        input.gravity = Gravity.CENTER
        input.setLetterSpacing(0.4f)
        input.setHint("••••")
        input.setTextColor(Skin.text(activity))
        input.setHintTextColor(Skin.muted(activity))
        input.background = Skin.stroked(Skin.pill(activity), Skin.divider(activity), 14, activity)
        input.setPadding(
            Skin.dp(activity, 12), Skin.dp(activity, 12),
            Skin.dp(activity, 12), Skin.dp(activity, 12)
        )
        return input
    }

    private fun focusInput(input: EditText, dialog: AlertDialog?) {
        input.requestFocus()
        try {
            dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        } catch (t: Throwable) {
        }
    }

    // ------------------------------------------------------------- misc

    private fun divider(): View = View(activity).apply {
        setBackgroundColor(Skin.divider(activity))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
    }

    private fun toast(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }
}

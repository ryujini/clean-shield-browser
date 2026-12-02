package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 앱 안 다운로드 목록 — 파일 탐색기 (v1.5.0 → v2.1.5, 요청 2).
 *
 * v2.1.4 까지는 받은 파일을 한 줄씩 죽 늘어놓은 목록이었습니다. v2.1.5 부터는
 * **일반 보관함**과 **잠금 보관함**을 각각 파일 탐색기처럼 씁니다.
 *
 *  - ➕ 새 폴더 · 폴더 들어가기 · ⬆ 상위 폴더/경로(breadcrumb)로 이동
 *  - ✏️ 파일·폴더 이름 바꾸기, 📁 다른 폴더로 파일(폴더) 옮기기
 *  - 🔀 정렬 (최신순 · 이름순 · 크기순)
 *  - 🗑️ 삭제 (폴더를 지우면 안의 파일은 위 폴더로 올라갑니다 — 파일은 지우지 않음)
 *  - 영상은 첫 장면 **썸네일**, 그 밖의 파일은 종류 아이콘 + 용량·날짜
 *  - 📱 폰에 저장된 동영상을 골라 앱 안 재생 창([VideoPlayerDialog])으로 바로 재생
 *
 * 폴더는 [DownloadLibrary] 에 적어 두는 **갈피**입니다. 실제 파일은 지금처럼 Download 폴더
 * (잠근 파일은 앱 전용 저장소)에 그대로 있어서, 폴더 정리로 파일이 복사되거나 사라지지 않습니다.
 * 4자리 비밀번호 잠금은 그대로입니다 — 잠금 보관함을 처음 열 때 비밀번호를 묻습니다.
 */
class DownloadsSheet(
    private val activity: Activity,
    private val onNeedsDeleteApproval: (List<Uri>) -> Unit = {},
    private val onPickPhoneVideo: (() -> Unit)? = null,
    /** 🕒 최근 본 영상에서 웹 영상을 골랐을 때 그 페이지로 보내는 일 (v2.1.6). */
    private val onOpenWeb: ((String) -> Unit)? = null,
    /** v2.1.8 (요구사항 5): 재생 창의 🔴 를 누를 때 포커스 녹화를 시작하는 일. */
    private val onRecordVideo: ((android.graphics.Rect?) -> Unit)? = null
) {

    /**
     * 창이 닫혔을 때(닫기·영상 재생·웹 이동 포함) 한 번 불립니다 (v2.1.6).
     * 앱이 들고 있는 창 참조를 비워, 재생 창을 닫았을 때 뒤에 탐색기가 남지 않게 합니다.
     */
    var onClosed: (() -> Unit)? = null

    private companion object {
        const val SORT_RECENT = 0
        const val SORT_NAME = 1
        const val SORT_SIZE = 2
    }

    private var dialog: AlertDialog? = null
    private val ui = Handler(Looper.getMainLooper())

    /** v2.1.7 (요구사항 3): 지금 내려받는 중인 파일들의 진행률 막대가 들어가는 칸. */
    private var progressBox: LinearLayout? = null

    /** 진행률 칸을 다시 그리는 동안 마지막으로 보이던 파일 수(다 받았는지 알아채는 데 씁니다). */
    private var lastActiveDownloads = 0

    private val progressTicker = object : Runnable {
        override fun run() {
            try {
                renderProgress()
            } catch (t: Throwable) {
            }
            if (dialog?.isShowing == true) ui.postDelayed(this, 800)
        }
    }

    private lateinit var listBox: LinearLayout
    private lateinit var countLabel: TextView
    private lateinit var crumbLabel: TextView
    private lateinit var upButton: TextView
    private lateinit var sortButton: TextView
    private var publicTab: TextView? = null
    private var lockedTab: TextView? = null

    private var files: List<DownloadedFile> = emptyList()
    private var locked: List<LockedFile> = emptyList()

    /** v2.1.8 (요구사항 5): 화면 녹화 파일(보관함의 Recording 폴더). */
    private var recordings: List<DownloadedFile> = emptyList()

    private var vault = DownloadLibrary.VAULT_PUBLIC
    private var currentPath = ""
    private var sort = SORT_RECENT

    /** 이 창을 여는 동안 잠금 보관함의 비밀번호를 한 번 넣었는지. 창을 닫으면 다시 잠깁니다. */
    private var lockedUnlocked = false

    /** 닫힘을 앱에 한 번만 알리기 위한 표시 (v2.1.6). */
    private var closedNotified = false

    private val thumbs = object : LruCache<String, Bitmap>(64) {}
    private val thumbPool: ExecutorService = Executors.newFixedThreadPool(2)
    private val thumbPending = HashSet<String>()

    // ---------------------------------------------------------------- 열기

    fun show() {
        // v2.2.0: 목록을 여는 도중에 무슨 일이 생겨도 앱 전체를 끄지 않습니다.
        // (v2.1.8 에서는 목록을 열자마자 앱이 까무러지는 일이 있었습니다.)
        try {
            showSheet()
        } catch (t: Throwable) {
            CrashLog.record(activity, t, "다운로드 목록 열기")
            try {
                toast("다운로드 목록을 여는 중에 문제가 생겼어요. 기록을 남겼습니다")
            } catch (ignored: Throwable) {
            }
        }
    }

    private fun showSheet() {
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

        // ── v2.3.0 (요구사항 22): 탐색기 머리를 세 줄로 정리했습니다.
        //  1줄: 지금 위치(경로) — 크게, 왼쪽에 ⬆(한 단계 위). 경로를 누르면 바로 그 폴더로 갑니다.
        //  2줄: 하는 일 — ➕ 새 폴더 · 🔀 정렬 · 🕒 최근영상 · 📱 폰 영상
        //  3줄: 보관함 탭 — 화면 폭을 정확히 반으로 나눈 붙임 단추
        val top = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        upButton = chip("⬆") { goUp() }
        upButton.textSize = 14f
        upButton.setPadding(Skin.dp(activity, 11), Skin.dp(activity, 5), Skin.dp(activity, 11), Skin.dp(activity, 5))
        top.addView(upButton)
        crumbLabel = TextView(activity).apply {
            text = "🏠 전체"
            textSize = 15f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Skin.text(activity))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            setPadding(Skin.dp(activity, 6), Skin.dp(activity, 6), Skin.dp(activity, 4), Skin.dp(activity, 6))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            isClickable = true
            setOnClickListener { showPathJump() }
        }
        top.addView(crumbLabel)
        body.addView(top)

        val tools = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Skin.dp(activity, 4), 0, Skin.dp(activity, 8))
        }
        tools.addView(chip("➕ 새 폴더") { askNewFolder() })
        sortButton = chip("🔀 최신순") { askSort() }
        tools.addView(sortButton)
        // v2.1.6 (요청 2): 🕒 최근 본 영상. 누르면 최근에 본 영상 목록이 열립니다.
        tools.addView(chip("🕒 최근영상") { showRecentVideos() })
        if (onPickPhoneVideo != null) {
            // v2.1.7 (요구사항 4): 누르면 이 목록 창을 확실히 닫고 나서 파일 선택기를 엽니다.
            tools.addView(chip("📱 폰 영상") { pickPhoneVideo() })
        }
        body.addView(tools)

        val tabs = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, Skin.dp(activity, 10))
        }
        publicTab = tab("📁 일반 보관함") { switchVault(DownloadLibrary.VAULT_PUBLIC) }
        val locked = tab("🔒 잠금 보관함") { switchVault(DownloadLibrary.VAULT_LOCKED) }
        lockedTab = locked
        // 붙임 단추처럼 보이게 마지막 칸의 오른쪽 여백을 없앱니다.
        (locked.layoutParams as? LinearLayout.LayoutParams)?.rightMargin = 0
        tabs.addView(publicTab)
        tabs.addView(locked)
        body.addView(tabs)

        // v2.1.7 (요구사항 3): 여러 파일을 동시에 받는 모습을 목록 맨 위에 보여 줍니다.
        progressBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, 0, 0, Skin.dp(activity, 2))
        }
        body.addView(progressBox)

        countLabel = TextView(activity).apply {
            text = ""
            textSize = 11.5f
            setTextColor(Skin.muted(activity))
            setPadding(Skin.dp(activity, 2), 0, Skin.dp(activity, 2), Skin.dp(activity, 6))
        }
        body.addView(countLabel)

        listBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        body.addView(listBox)

        val footer = TextView(activity).apply {
            // v2.1.8 (요구사항 2): 받은 파일·녹화는 앱 보관함에 있어 갤러리·내 파일에 안 보입니다.
            // 필요한 파일만 📲 폰으로 내보내기 로 공용 폴더에 내보낼 수 있습니다.
            text = "🗂 폰의 Download 폴더 열기"
            textSize = 12f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Skin.ACCENT)
            gravity = Gravity.CENTER
            setPadding(Skin.dp(activity, 10), Skin.dp(activity, 14), Skin.dp(activity, 10), Skin.dp(activity, 6))
            setOnClickListener { DownloadsFolder.open(activity) }
        }
        body.addView(footer)

        dialog = Dialogs.show(
            activity = activity,
            title = "⬇ 다운로드 탐색기",
            content = body,
            buttons = listOf(DlgButton("닫기")),
            maxHeightFraction = 0.94f,
            onDismiss = { dialog = null }
        )
        reload()
        lastActiveDownloads = DownloadCenter.activeCount()
        ui.post(progressTicker)
    }

    fun dismiss() {
        ui.removeCallbacks(progressTicker)
        // v2.1.9: 창을 스스로 닫았으면 "하던 일" 메모를 지워, 다음 실행에서 오류로 오해하지 않게 합니다.
        try {
            CrashLog.clearStep(activity)
        } catch (t: Throwable) {
        }
        try {
            dialog?.dismiss()
        } catch (t: Throwable) {
        }
        dialog = null
        // 창을 닫으면 잠금 보관함은 다시 잠깁니다.
        lockedUnlocked = false
        try {
            thumbPool.shutdownNow()
        } catch (t: Throwable) {
        }
        // v2.1.6: 이 창이 완전히 닫혔음을 앱에 알립니다(참조를 비워, 뒤에 다시 뜨지 않게).
        if (!closedNotified) {
            closedNotified = true
            try {
                onClosed?.invoke()
            } catch (t: Throwable) {
            }
        }
    }

    /** 창이 떠 있는지 (테스트·앱에서 확인할 때). */
    val isShowing: Boolean
        get() = try {
            dialog?.isShowing == true
        } catch (t: Throwable) {
            false
        }

    /**
     * 📱 폰 영상 (v2.1.7, 요구사항 4).
     *
     * 파일 선택기를 열기 **전에** 이 목록 창을 닫습니다. 창을 닫으면 앱이 들고 있는 참조도
     * [onClosed] 로 비워지므로, 영상을 다 보고 돌아와도 뒤에 목록 창이 다시 남지 않습니다.
     */
    fun pickPhoneVideo() {
        val pick = onPickPhoneVideo ?: return
        dismiss()
        dialog = null
        pick()
    }

    /**
     * 지금 내려받는 중인 파일들의 진행률을 목록 맨 위에 그립니다 (v2.1.7, 요구사항 3).
     * 다 받은 파일이 있으면 목록도 한 번 새로 고칩니다.
     */
    private fun renderProgress() {
        val box = progressBox ?: return
        if (dialog?.isShowing != true) return
        val jobs = DownloadCenter.active()
        if (jobs.isEmpty()) {
            box.removeAllViews()
            box.visibility = View.GONE
            if (lastActiveDownloads > 0) {
                lastActiveDownloads = 0
                reload()
            }
            return
        }
        box.visibility = View.VISIBLE
        box.removeAllViews()
        if (jobs.size < lastActiveDownloads) {
            // 하나가 다 받아졌습니다: 목록에 새 파일이 나타나게 다시 그립니다.
            lastActiveDownloads = jobs.size
            reload()
        } else {
            lastActiveDownloads = jobs.size
        }
        val title = TextView(activity).apply {
            text = if (jobs.size > 1) "⬇ 내려받는 중 " + jobs.size + "개" else "⬇ 내려받는 중"
            textSize = 12f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Skin.ACCENT)
            setPadding(Skin.dp(activity, 2), Skin.dp(activity, 2), 0, Skin.dp(activity, 4))
        }
        box.addView(title)
        for (job in jobs) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(Skin.dp(activity, 2), Skin.dp(activity, 4), Skin.dp(activity, 2), Skin.dp(activity, 8))
            }
            row.addView(TextView(activity).apply {
                text = job.name
                textSize = 12.5f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(Skin.text(activity))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
            })
            row.addView(TextView(activity).apply {
                text = DownloadCenter.progressText(job)
                textSize = 11f
                setTextColor(Skin.muted(activity))
                setPadding(0, Skin.dp(activity, 1), 0, Skin.dp(activity, 3))
            })
            row.addView(ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = if (job.state == DownloadCenter.STATE_QUEUED) 0 else job.percent
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Skin.dp(activity, 6)
                )
            })
            box.addView(row)
        }
        box.addView(divider())
        Skin.skin(box)
    }

    /** 파일 목록을 다시 읽고 지금 폴더를 다시 그립니다. */
    fun reload() {
        // v2.2.0: 목록을 다시 읽고 그리는 동안의 어떤 예외도 앱을 끄지 않게 막습니다.
        try {
            reloadNow()
        } catch (t: Throwable) {
            CrashLog.record(activity, t, "다운로드 목록 다시 읽기")
        }
    }

    private fun reloadNow() {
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
        // v2.1.8 (요구사항 5): 녹화 파일은 목록의 🔴 Recording 폴더에서 따로 보여 줍니다.
        recordings = try {
            PrivateStore.listRecordings(activity).mapNotNull { PrivateStore.asDownloaded(activity, it) }
        } catch (t: Throwable) {
            emptyList()
        }
        // 사라진 파일의 갈피는 지웁니다(폴더는 사용자가 지울 때까지 그대로 둡니다).
        try {
            DownloadLibrary.prune(
                activity,
                DownloadLibrary.VAULT_PUBLIC,
                files.map { keyOf(it) }.toSet()
            )
            DownloadLibrary.prune(
                activity,
                DownloadLibrary.VAULT_LOCKED,
                locked.map { it.name }.toSet()
            )
        } catch (t: Throwable) {
        }
        render()
    }

    // ---------------------------------------------------------------- 그리기

    private fun render() {
        // v2.2.0: 폴더 이동·정렬·보관함 전환은 모두 render 로 끝나므로, 어느 길로 들어와도
        // 예외가 나면 화면만 멈추고 앱은 살아 있게 합니다.
        try {
            renderNow()
        } catch (t: Throwable) {
            CrashLog.record(activity, t, "다운로드 목록 그리기")
        }
    }

    private fun renderNow() {
        if (!this::listBox.isInitialized) return
        if (dialog?.isShowing != true) return
        val snap = DownloadLibrary.snapshot(activity, vault)

        crumbLabel.text = if (currentPath.isEmpty()) {
            "🏠 전체"
        } else {
            "🏠 전체 › " + currentPath.split("/").joinToString(" › ")
        }
        upButton.visibility = if (currentPath.isEmpty()) View.GONE else View.VISIBLE

        sortButton.text = "🔀 " + sortLabel()
        renderTabs()

        listBox.removeAllViews()

        val folderRows = snap.children(currentPath)
        // v2.1.8 (요구사항 5): 일반 보관함 맨 위에 🔴 Recording 폴더를 늘 보여 줍니다.
        val showRecordingFolder = vault == DownloadLibrary.VAULT_PUBLIC && currentPath.isEmpty()
        val inRecordingFolder = vault == DownloadLibrary.VAULT_PUBLIC && currentPath == PrivateStore.RECORDING
        val publicHere = if (vault == DownloadLibrary.VAULT_PUBLIC && !inRecordingFolder) {
            files.filter { snap.folderOf(keyOf(it)) == currentPath }
        } else {
            emptyList()
        }
        val recordingHere = if (inRecordingFolder) recordings else emptyList<DownloadedFile>()
        val lockedHere = if (vault == DownloadLibrary.VAULT_LOCKED) {
            locked.filter { snap.folderOf(it.name) == currentPath }
        } else {
            emptyList()
        }

        val fileRows = ArrayList<Any>()
        fileRows.addAll(publicHere)
        fileRows.addAll(recordingHere)
        fileRows.addAll(lockedHere)
        sortRows(fileRows)

        val folderCount = folderRows.size + (if (showRecordingFolder) 1 else 0)
        val total = folderCount + fileRows.size
        countLabel.text = when {
            inRecordingFolder && fileRows.isEmpty() ->
                "🔴 Recording 폴더는 비어 있어요. 영상 전체화면이나 재생 창에서 🔴 를 눌러 녹화하세요."
            total == 0 -> if (vault == DownloadLibrary.VAULT_LOCKED) {
                "이 폴더는 비어 있어요. 잠근 파일은 여기에만 보입니다."
            } else {
                "이 폴더는 비어 있어요."
            }
            else -> "폴더 " + folderCount + " · 파일 " + fileRows.size + " · " + sortLabel()
        }

        if (currentPath.isNotEmpty()) {
            listBox.addView(upRow())
        }

        if (showRecordingFolder) {
            listBox.addView(divider())
            listBox.addView(folderRow(PrivateStore.RECORDING, recordings.size, label = "🔴 " + PrivateStore.RECORDING))
        }
        for (child in folderRows) {
            listBox.addView(divider())
            listBox.addView(folderRow(child, snap.fileCount(child)))
        }
        for (item in fileRows) {
            listBox.addView(divider())
            when (item) {
                is DownloadedFile -> listBox.addView(publicRow(item))
                is LockedFile -> listBox.addView(lockedRow(item))
            }
        }

        if (total == 0) {
            listBox.addView(TextView(activity).apply {
                text = if (vault == DownloadLibrary.VAULT_LOCKED) {
                    "아직 잠근 파일이 없어요.\n일반 보관함에서 파일을 길게 눌러 🔒 잠글 수 있어요."
                } else {
                    "아직 받아 둔 파일이 없어요.\n영상을 내려받거나, 위의 📱 폰 영상으로 휴대폰 동영상을 바로 열어 보세요."
                }
                textSize = 13f
                setTextColor(Skin.muted(activity))
                setLineSpacing(Skin.dp(activity, 3).toFloat(), 1f)
                setPadding(Skin.dp(activity, 2), Skin.dp(activity, 8), Skin.dp(activity, 2), Skin.dp(activity, 12))
            })
        }

        // 새로 만든 줄에도 고른 글꼴·글자 크기를 다시 입힙니다.
        Skin.skin(listBox)
    }

    private fun renderTabs() {
        styleTab(publicTab, "📁 일반 보관함 " + files.size, vault == DownloadLibrary.VAULT_PUBLIC)
        styleTab(lockedTab, "🔒 잠금 보관함 " + locked.size, vault == DownloadLibrary.VAULT_LOCKED)
    }

    private fun styleTab(view: TextView?, label: String, selected: Boolean) {
        val tab = view ?: return
        tab.text = label
        tab.setTextColor(if (selected) android.graphics.Color.WHITE else Skin.muted(activity))
        tab.background = Skin.rounded(
            if (selected) Skin.ACCENT else Skin.pill(activity),
            14,
            activity
        )
        tab.typeface = Typeface.create(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun sortRows(rows: MutableList<Any>) {
        val comparator = when (sort) {
            SORT_NAME -> Comparator<Any> { a, b ->
                nameOf(a).lowercase().compareTo(nameOf(b).lowercase())
            }
            SORT_SIZE -> Comparator<Any> { a, b -> sizeOf(b).compareTo(sizeOf(a)) }
            else -> Comparator<Any> { a, b -> timeOf(b).compareTo(timeOf(a)) }
        }
        rows.sortWith(comparator)
    }

    private fun nameOf(item: Any): String = when (item) {
        is DownloadedFile -> item.name
        is LockedFile -> item.name
        else -> ""
    }

    private fun sizeOf(item: Any): Long = when (item) {
        is DownloadedFile -> item.size
        is LockedFile -> item.size
        else -> 0L
    }

    private fun timeOf(item: Any): Long = when (item) {
        is DownloadedFile -> item.modified
        is LockedFile -> if (item.modified > 0) item.modified else item.addedAt
        else -> 0L
    }

    // ---------------------------------------------------------------- 줄

    private fun upRow(): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Skin.dp(activity, 2), Skin.dp(activity, 11), Skin.dp(activity, 2), Skin.dp(activity, 11))
            isClickable = true
        }
        row.addView(iconBox("⬆"))
        row.addView(TextView(activity).apply {
            text = if (DownloadLibrary.parentOf(currentPath).isEmpty()) {
                "⬆ 전체로"
            } else {
                "⬆ " + DownloadLibrary.nameOf(DownloadLibrary.parentOf(currentPath)) + " 폴더로"
            }
            textSize = 13.5f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Skin.muted(activity))
            setPadding(Skin.dp(activity, 10), 0, 0, 0)
        })
        row.setOnClickListener { goUp() }
        return row
    }

    private fun folderRow(path: String, count: Int, label: String? = null): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Skin.dp(activity, 2), Skin.dp(activity, 10), Skin.dp(activity, 2), Skin.dp(activity, 10))
            isClickable = true
        }
        row.addView(iconBox(if (label != null) "🔴" else "📁"))
        val texts = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(Skin.dp(activity, 10), 0, 0, 0)
        }
        texts.addView(TextView(activity).apply {
            text = label ?: DownloadLibrary.nameOf(path)
            textSize = 13.5f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Skin.text(activity))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        texts.addView(TextView(activity).apply {
            text = if (label != null) "화면 녹화 · 파일 " + count + "개" else "폴더 · 파일 " + count + "개"
            textSize = 11.5f
            setTextColor(Skin.muted(activity))
        })
        row.addView(texts)
        // 녹화 폴더는 갈피(폴더 갈피)가 아니라 앱 보관함의 실제 폴더라, 이름 바꾸기·옮기기가 없습니다.
        if (label == null) row.addView(moreButton { folderMenu(path) })
        row.setOnClickListener { enterFolder(path) }
        if (label == null) {
            row.setOnLongClickListener {
                folderMenu(path)
                true
            }
        }
        return row
    }

    private fun publicRow(file: DownloadedFile): View {
        val when_ = DownloadsStore.formatDate(file.modified)
        val mark = when {
            file.recording -> "🔴 화면 녹화"
            file.private -> "🔐 앱 보관함"
            else -> ""
        }
        val row = fileRowShell(
            name = file.name,
            subtitle = DownloadsStore.formatSize(file.size) +
                (if (when_.isBlank()) "" else " · " + when_) +
                (if (mark.isBlank()) "" else " · " + mark),
            uri = file.uri,
            video = isVideo(file.name, file.mime),
            lockedMark = false,
            // v2.2.0: 보관함 파일은 실제 경로를 함께 넘겨, 첫 장면을 뽑아도 되는지 미리 봅니다.
            filePath = file.path,
            onMore = { menuForPublic(file) }
        )
        row.setOnClickListener { openPublic(file) }
        row.setOnLongClickListener {
            menuForPublic(file)
            true
        }
        return row
    }

    private fun lockedRow(item: LockedFile): View {
        val when_ = DownloadsStore.formatDate(if (item.modified > 0) item.modified else item.addedAt)
        val row = fileRowShell(
            name = item.name,
            subtitle = DownloadsStore.formatSize(item.size) +
                (if (when_.isBlank()) "" else " · " + when_) + " · 비밀번호 잠김",
            uri = LockedStore.asDownloadedFile(activity, item)?.uri,
            video = isVideo(item.name, item.mime),
            lockedMark = true,
            onMore = { menuForLocked(item) }
        )
        row.setOnClickListener { openLocked(item) }
        row.setOnLongClickListener {
            menuForLocked(item)
            true
        }
        return row
    }

    private fun fileRowShell(
        name: String,
        subtitle: String,
        uri: Uri?,
        video: Boolean,
        lockedMark: Boolean,
        filePath: String? = null,
        onMore: () -> Unit
    ): LinearLayout {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Skin.dp(activity, 2), Skin.dp(activity, 9), Skin.dp(activity, 2), Skin.dp(activity, 9))
            isClickable = true
        }
        row.addView(fileIcon(name, uri, video, filePath))
        val texts = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(Skin.dp(activity, 10), 0, 0, 0)
        }
        texts.addView(TextView(activity).apply {
            text = (if (lockedMark) "🔒 " else "") + name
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
        row.addView(texts)
        row.addView(moreButton(onMore))
        return row
    }

    /** 영상이면 첫 장면 썸네일, 아니면(또는 못 읽으면) 종류 아이콘. */
    private fun fileIcon(name: String, uri: Uri?, video: Boolean, filePath: String? = null): View {
        val size = Skin.dp(activity, 44)
        val box = FrameLayout(activity).apply {
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = Skin.rounded(Skin.pill(activity), 12, activity)
        }
        val fallback = TextView(activity).apply {
            text = iconFor(name)
            textSize = 19f
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        box.addView(fallback)
        if (video && uri != null) {
            val image = ImageView(activity).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            box.addView(image)
            loadThumb(name + "|" + uri, uri, image, filePath)
        }
        return box
    }

    private fun iconBox(emoji: String): View {
        val size = Skin.dp(activity, 44)
        return TextView(activity).apply {
            text = emoji
            textSize = 19f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = Skin.rounded(Skin.pill(activity), 12, activity)
        }
    }

    private fun moreButton(action: () -> Unit): TextView {
        return TextView(activity).apply {
            text = "⋯"
            textSize = 17f
            setTextColor(Skin.muted(activity))
            gravity = Gravity.CENTER
            setPadding(Skin.dp(activity, 12), Skin.dp(activity, 6), Skin.dp(activity, 8), Skin.dp(activity, 6))
            isClickable = true
            setOnClickListener { action() }
        }
    }

    private fun iconFor(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            ext in setOf("mp4", "mkv", "webm", "mov", "m4v", "3gp", "ts", "m2ts", "avi", "flv", "wmv", "mpg", "mpeg", "ogv") -> "🎬"
            ext in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic") -> "🖼"
            ext in setOf("mp3", "m4a", "aac", "wav", "ogg", "flac") -> "🎵"
            ext in setOf("pdf") -> "📄"
            ext in setOf("zip", "rar", "7z", "tar", "gz") -> "📦"
            ext in setOf("apk") -> "📱"
            ext in setOf("doc", "docx", "hwp", "hwpx", "txt", "rtf") -> "📝"
            ext in setOf("xls", "xlsx", "csv") -> "📊"
            ext in setOf("ppt", "pptx") -> "📽"
            else -> "📄"
        }
    }

    private fun isVideo(name: String, mime: String): Boolean =
        VideoPlayerDialog.isVideoFile(name) || mime.startsWith("video/", ignoreCase = true)

    // ---------------------------------------------------------------- 썸네일

    private fun loadThumb(key: String, uri: Uri, target: ImageView, filePath: String? = null) {
        val cached = thumbs.get(key)
        if (cached != null) {
            target.setImageBitmap(cached)
            return
        }
        target.tag = key
        if (thumbPending.contains(key)) return
        // v2.2.0: 끝나지 않았거나 깨진 영상(화면 녹화가 도중에 끝난 파일 등)은 해독기에
        // 넘기지 않습니다. 넘기면 네이티브 해독기가 앱을 통째로 꺼 버릴 수 있습니다.
        val local = localFileOf(uri, filePath)
        if (!VideoFileCheck.thumbSafe(local)) return
        thumbPending.add(key)
        try {
            thumbPool.execute {
                // v2.1.9: 첫 장면을 뽑는 일은 네이티브 해독기를 거치므로, 도중에 앱이 통째로 죽으면
                // 예외 처리기가 불리지 않습니다. 하던 일을 먼저 적어 두고(다음 실행에서 단서가 됩니다)
                // 끝나면 지웁니다.
                CrashLog.step(activity, "다운로드 목록 · 첫 장면 읽기: " + key.substringBefore("|"))
                val bitmap = try {
                    makeThumb(uri)
                } catch (t: Throwable) {
                    null
                } finally {
                    CrashLog.clearStep(activity)
                }
                ui.post {
                    thumbPending.remove(key)
                    try {
                        if (bitmap != null) {
                            thumbs.put(key, bitmap)
                            if (target.tag == key) target.setImageBitmap(bitmap)
                        }
                    } catch (t: Throwable) {
                        // 창이 이미 닫혀 뷰가 떨어져 나갔을 수 있습니다. 무시합니다.
                    }
                }
            }
        } catch (t: Throwable) {
            thumbPending.remove(key)
        }
    }

    /**
     * 영상에서 첫 장면을 뽑습니다 (v2.1.8 → v2.1.9).
     *
     * MediaMetadataRetriever 는 깨졌거나 아직 다 안 써진 영상에서 앱을 통째로 죽일 수 있는
     * 네이티브 코드를 부릅니다. 그래서 모든 단계를 Throwable 까지 잡는 try/catch 로 감싸고,
     * 어느 단계에서 실패했는지 남기도록 했습니다. 실패하면 썸네일 없이(🎬 아이콘으로) 그립니다.
     */
    /**
     * 화면 녹화에서 첫 장면을 뽑습니다 (v2.2.0: 해독기가 부르는 모든 단계를 하나씩 감쌌습니다).
     *
     * MediaMetadataRetriever 는 깨졌거나 아직 다 안 써진 영상에서 앱을 통째로 죽일 수 있는
     * 네이티브 코드를 부릅니다. 그래서 모든 단계를 Throwable 까지 잡는 try/catch 로 감싸고,
     * 어느 단계에서 실패했는지 남기도록 했습니다. 실패하면 썸네일 없이(🎬 아이콘으로) 그립니다.
     */
    private fun makeThumb(uri: Uri): Bitmap? {
        var retriever: MediaMetadataRetriever? = null
        return try {
            CrashLog.step(activity, "썸네일 · 해독기 열기")
            retriever = MediaMetadataRetriever()
            retriever.setDataSource(activity, uri)
            CrashLog.step(activity, "썸네일 · 첫 장면 뽑기")
            val frame = try {
                retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } catch (t: Throwable) {
                null
            } ?: try {
                retriever.frameAtTime
            } catch (t: Throwable) {
                null
            }
            if (frame == null) return null
            CrashLog.step(activity, "썸네일 · 정사각형으로 줄이기")
            squareThumb(frame)
        } catch (t: Throwable) {
            null
        } finally {
            try {
                retriever?.release()
            } catch (t: Throwable) {
            }
        }
    }

    /**
     * 해독기에 넘길 수 있는 실제 파일이면 그 파일을, 아니면 null 을 돌려줍니다.
     * 앱 보관함 파일은 목록이 들고 있는 경로를 그대로 쓰고, content:// 는 판단하지 않습니다.
     */
    private fun localFileOf(uri: Uri, filePath: String?): File? {
        if (!filePath.isNullOrBlank()) {
            return try {
                File(filePath)
            } catch (t: Throwable) {
                null
            }
        }
        return try {
            if (uri.scheme == "file") File(uri.path ?: return null) else null
        } catch (t: Throwable) {
            null
        }
    }

    private fun squareThumb(source: Bitmap): Bitmap? {
        return try {
            val side = Math.min(source.width, source.height)
            if (side <= 0) return null
            val x = (source.width - side) / 2
            val y = (source.height - side) / 2
            val square = Bitmap.createBitmap(source, x, y, side, side)
            val target = Skin.dp(activity, 44) * 2
            val scaled = Bitmap.createScaledBitmap(square, target, target, true)
            if (scaled !== square) square.recycle()
            if (source !== square) source.recycle()
            scaled
        } catch (t: Throwable) {
            null
        }
    }

    // ---------------------------------------------------------------- 이동·폴더

    private fun enterFolder(path: String) {
        currentPath = path
        render()
    }

    private fun goUp() {
        val parent = DownloadLibrary.parentOf(currentPath)
        if (parent == currentPath) return
        currentPath = parent
        render()
    }

    private fun switchVault(target: String) {
        if (vault == target) return
        if (target == DownloadLibrary.VAULT_LOCKED && !lockedUnlocked && LockedStore.hasPin(activity)) {
            askPin("🔒 잠금 보관함", "잠근 파일을 보려면") {
                lockedUnlocked = true
                vault = target
                currentPath = ""
                render()
            }
            return
        }
        if (target == DownloadLibrary.VAULT_LOCKED) lockedUnlocked = true
        vault = target
        currentPath = ""
        render()
    }

    /** 경로를 눌렀을 때: 위쪽 폴더 중 하나로 곧장 갑니다. */
    private fun showPathJump() {
        if (currentPath.isEmpty()) {
            toast("지금은 맨 위 폴더예요")
            return
        }
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("🏠 전체" to { currentPath = ""; render() })
        var acc = ""
        for (part in currentPath.split("/")) {
            acc = if (acc.isEmpty()) part else acc + "/" + part
            val target = acc
            items.add("📁 " + part to { currentPath = target; render() })
        }
        var menu: AlertDialog? = null
        menu = actionMenu("이동할 폴더", items) { menu?.dismiss() }
    }

    private fun askNewFolder(then: ((String) -> Unit)? = null) {
        askName("➕ 새 폴더", "") { name ->
            val created = DownloadLibrary.createFolder(activity, vault, currentPath, name)
            if (created == null) {
                toast("같은 이름의 폴더가 이미 있어요")
                return@askName
            }
            toast("'" + DownloadLibrary.nameOf(created) + "' 폴더를 만들었어요")
            render()
            then?.invoke(created)
        }
    }

    private fun askSort() {
        val options = listOf(
            "🕐 최신순" to SORT_RECENT,
            "🔤 이름순" to SORT_NAME,
            "💾 크기순" to SORT_SIZE
        )
        var menu: AlertDialog? = null
        val items = ArrayList<Pair<String, () -> Unit>>()
        for ((label, value) in options) {
            val mark = if (sort == value) "✓ " else "  "
            val action: () -> Unit = {
                sort = value
                render()
            }
            items.add(Pair(mark + label, action))
        }
        menu = actionMenu("🔀 정렬", items) { menu?.dismiss() }
    }

    private fun folderMenu(path: String) {
        var menu: AlertDialog? = null
        val items = listOf(
            "📂 열기" to { enterFolder(path) },
            "✏️ 이름 바꾸기" to { renameFolderFlow(path) },
            "📁 이동" to { moveFolderFlow(path) },
            "🗑️ 삭제" to { confirmDeleteFolder(path) }
        )
        menu = actionMenu(DownloadLibrary.nameOf(path), items) { menu?.dismiss() }
    }

    private fun renameFolderFlow(path: String) {
        askName("✏️ 폴더 이름 바꾸기", DownloadLibrary.nameOf(path)) { name ->
            val moved = DownloadLibrary.renameFolder(activity, vault, path, name)
            if (moved == null) {
                toast("이름을 바꾸지 못했어요")
            } else {
                toast("이름을 바꿨어요")
                // 그 폴더 안을 보고 있었다면 그대로 새 이름 안에 머뭅니다.
                currentPath = when {
                    currentPath == path -> moved
                    currentPath.startsWith("$path/") -> moved + currentPath.removePrefix(path)
                    else -> currentPath
                }
                render()
            }
        }
    }

    private fun moveFolderFlow(path: String) {
        pickFolder("📁 '" + DownloadLibrary.nameOf(path) + "' 을(를) 어디로 옮길까요?", path) { target ->
            if (DownloadLibrary.moveFolder(activity, vault, path, target)) {
                toast(
                    if (target.isEmpty()) "맨 위로 옮겼어요"
                    else "'" + DownloadLibrary.nameOf(target) + "' 폴더로 옮겼어요"
                )
                render()
            } else {
                toast("그 폴더 안으로는 옮길 수 없어요")
            }
        }
    }

    private fun confirmDeleteFolder(path: String) {
        val snap = DownloadLibrary.snapshot(activity, vault)
        val count = snap.placements.values.count { it == path || it.startsWith("$path/") }
        Dialogs.show(
            activity,
            "폴더 지우기",
            null,
            listOf(
                DlgButton("폴더 지우기", DlgButton.Role.DANGER) {
                    DownloadLibrary.deleteFolder(activity, vault, path)
                    toast(
                        if (count > 0) "폴더를 지웠어요. 파일 " + count + "개는 위 폴더로 옮겼어요"
                        else "폴더를 지웠어요"
                    )
                    if (currentPath == path || currentPath.startsWith("$path/")) {
                        currentPath = DownloadLibrary.parentOf(path)
                    }
                    render()
                },
                DlgButton("취소")
            ),
            DownloadLibrary.nameOf(path) + " 폴더를 지울까요?\n" +
                (if (count > 0) "안에 있던 파일 " + count + "개는 지우지 않고 바로 위 폴더로 옮깁니다." else "빈 폴더입니다.")
        )
    }

    /** 폴더 하나를 고르는 창. 맨 위(전체)와 각 폴더, 그리고 새 폴더 만들기를 함께 보여 줍니다. */
    private fun pickFolder(title: String, exclude: String, onPick: (String) -> Unit) {
        val snap = DownloadLibrary.snapshot(activity, vault)
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        var menu: AlertDialog? = null

        fun row(label: String, action: () -> Unit) {
            box.addView(TextView(activity).apply {
                text = label
                textSize = 14f
                setTextColor(Skin.text(activity))
                setPadding(Skin.dp(activity, 4), Skin.dp(activity, 12), Skin.dp(activity, 4), Skin.dp(activity, 12))
                isClickable = true
                setOnClickListener {
                    try {
                        menu?.dismiss()
                    } catch (t: Throwable) {
                    }
                    action()
                }
            })
        }

        row("🏠 전체 (맨 위)") { onPick("") }
        for ((path, depth) in DownloadLibrary.tree(snap, exclude)) {
            row("　".repeat(depth) + "📁 " + DownloadLibrary.nameOf(path)) { onPick(path) }
        }
        box.addView(divider())
        row("➕ 새 폴더 만들기") {
            askNewFolder { created -> onPick(created) }
        }

        menu = Dialogs.show(
            activity,
            title,
            box,
            listOf(DlgButton("취소")),
            maxHeightFraction = 0.66f
        )
    }

    private fun moveFileFlow(key: String, name: String) {
        pickFolder("📁 '$name' 을(를) 어디로 옮길까요?", "") { target ->
            DownloadLibrary.moveFile(activity, vault, key, target)
            toast(
                if (target.isEmpty()) "맨 위로 옮겼어요"
                else "'" + DownloadLibrary.nameOf(target) + "' 폴더로 옮겼어요"
            )
            render()
        }
    }

    // ---------------------------------------------------------------- 동작

    private fun keyOf(file: DownloadedFile): String = file.name.lowercase() + "|" + file.size

    private fun openPublic(file: DownloadedFile) {
        // v2.0.0 (요청 6): 영상 파일은 폰의 다른 앱 대신 지니브라우저 안 재생 창에서 엽니다.
        // v2.1.0: 확장자를 몰라도 .ts·.avi 처럼 파일이 video/* 로 잡혔으면 앱 안에서 재생합니다.
        if (isVideo(file.name, file.mime)) {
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

    /** 앱 안 재생 창을 엽니다 (v2.0.0, 요청 6 → v2.1.6). */
    private fun openVideo(name: String, uri: Uri, secret: Boolean = false) {
        try {
            // v2.1.3: 재생 창은 이제 Activity 화면 위에 직접 얹히므로, 뒤에 떠 있는
            // 다운로드 목록 창(다른 창)이 영상을 가리지 않도록 먼저 닫습니다.
            // v2.1.6: 닫힘을 앱에도 알려, 재생 창을 닫았을 때 탐색기가 뒤에 다시 뜨지 않게 합니다.
            dismiss()
            val player = VideoPlayerDialog(
                activity = activity,
                title = name,
                uri = uri,
                // 잠금 보관함의 비밀 영상은 🕒 최근 기록에 남기지 않습니다.
                recordRecent = !secret
            )
            // v2.1.8 (요구사항 5): 재생 창 안의 🔴 로 포커스 녹화를 시작합니다.
            if (onRecordVideo != null) player.onRecord = onRecordVideo
            player.show()
        } catch (t: Throwable) {
            toast("영상을 열지 못했어요")
        }
    }

    /**
     * 🕒 최근 본 영상 목록 (v2.1.6, 요청 2).
     *
     * 앱 안 재생 창으로 본 영상(받은 파일·📱 폰 영상)과 웹 전체 화면으로 본 페이지를 한 목록에
     * 최근 순으로 보여 줍니다. 파일을 누르면 바로 다시 재생하고, 웹 페이지를 누르면 탐색기를 닫고
     * 그 페이지로 갑니다. 길게 누르면 그 기록만 지웁니다(파일은 지우지 않습니다).
     */
    private fun showRecentVideos() {
        val items = RecentVideos.list(activity)
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        var menu: AlertDialog? = null

        if (items.isEmpty()) {
            box.addView(TextView(activity).apply {
                text = "아직 최근에 본 영상이 없어요.\n영상을 한 번 열어 보면 여기에 쌓입니다."
                textSize = 13f
                setTextColor(Skin.muted(activity))
                setLineSpacing(Skin.dp(activity, 3).toFloat(), 1f)
                setPadding(Skin.dp(activity, 2), Skin.dp(activity, 8), Skin.dp(activity, 2), Skin.dp(activity, 12))
            })
        } else {
            for ((index, item) in items.withIndex()) {
                if (index > 0) box.addView(divider())
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(
                        Skin.dp(activity, 2), Skin.dp(activity, 10),
                        Skin.dp(activity, 2), Skin.dp(activity, 10)
                    )
                    isClickable = true
                }
                row.addView(iconBox(if (item.isWeb) "🌐" else "🎬"))
                val texts = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setPadding(Skin.dp(activity, 10), 0, 0, 0)
                }
                texts.addView(TextView(activity).apply {
                    text = item.title
                    textSize = 13.5f
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                    setTextColor(Skin.text(activity))
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                })
                texts.addView(TextView(activity).apply {
                    val whenText = RecentVideos.formatWhen(item.watchedAt)
                    text = (if (item.isWeb) "웹 영상" else "앱 재생") +
                        (if (whenText.isBlank()) "" else " · " + whenText)
                    textSize = 11.5f
                    setTextColor(Skin.muted(activity))
                })
                row.addView(texts)
                row.setOnClickListener {
                    try {
                        menu?.dismiss()
                    } catch (t: Throwable) {
                    }
                    openRecent(item)
                }
                row.setOnLongClickListener {
                    RecentVideos.remove(activity, item)
                    toast("이 기록을 지웠어요")
                    try {
                        menu?.dismiss()
                    } catch (t: Throwable) {
                    }
                    true
                }
                box.addView(row)
            }
        }

        menu = Dialogs.show(
            activity = activity,
            title = "🕒 최근 본 영상",
            content = box,
            buttons = listOf(DlgButton("닫기")),
            maxHeightFraction = 0.7f
        )
    }

    /** 최근 목록 한 줄을 누른 결과. 파일은 다시 재생, 웹은 그 페이지로 이동합니다. */
    private fun openRecent(item: RecentVideos.Item) {
        if (item.isWeb) {
            if (item.target.isBlank()) {
                toast("페이지 주소가 없어요")
                return
            }
            // 탐색기를 닫고 그 페이지로 갑니다(뒤에 창이 남지 않게).
            dismiss()
            val open = onOpenWeb
            if (open == null) {
                toast("페이지를 열지 못했어요")
            } else {
                open(item.target)
            }
            return
        }
        val uri = try {
            Uri.parse(item.target)
        } catch (t: Throwable) {
            null
        }
        if (uri == null || !recentTargetExists(uri)) {
            RecentVideos.remove(activity, item)
            toast("이 영상을 찾지 못했어요. 기록에서 지웠어요")
            return
        }
        openVideo(item.title, uri)
    }

    /** 최근 기록의 파일이 아직 있는지 (지워진 영상을 누르면 안내하고 기록을 지웁니다). */
    private fun recentTargetExists(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: ""
        if (scheme == "content") {
            return try {
                val fd = activity.contentResolver.openFileDescriptor(uri, "r")
                if (fd == null) {
                    false
                } else {
                    try {
                        fd.close()
                    } catch (t: Throwable) {
                    }
                    true
                }
            } catch (t: Throwable) {
                false
            }
        }
        if (scheme == "file") {
            return try {
                val path = uri.path ?: return false
                java.io.File(path).exists()
            } catch (t: Throwable) {
                false
            }
        }
        return false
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
        val items = ArrayList<Pair<String, () -> Unit>>()
        // v2.3.0 (요구사항 11): ⋮ 메뉴 글자를 짧고 같은 길이로 맞췄습니다.
        items.add("📂 열기" to { openPublic(file) })
        items.add("📤 공유" to { sharePublic(file) })
        // v2.1.8 (요구사항 2): 앱 보관함 파일은 사용자가 원할 때만 폰(갤러리·내 파일)으로 내보냅니다.
        if (file.private) items.add("📲 폰으로 내보내기" to { exportToPhone(file) })
        items.add("📁 이동" to { moveFileFlow(keyOf(file), file.name) })
        items.add("✏️ 이름 바꾸기" to { renamePublic(file) })
        items.add("🔒 잠그기" to { lockFile(file) })
        items.add("🗑️ 삭제" to { confirmDeletePublic(file) })
        menu = actionMenu(shortTitle(file.name), items) { menu?.dismiss() }
    }

    /** 📤 폰으로 내보내기 (v2.1.8, 요구사항 2) — 보관함 원본은 그대로 두고 공용 Download 로 사본을 냅니다. */
    private fun exportToPhone(file: DownloadedFile) {
        val uri = try {
            PrivateStore.export(activity, file)
        } catch (t: Throwable) {
            null
        }
        if (uri != null) {
            toast("폰의 Download/CleanShield 폴더로 내보냈어요. 갤러리·내 파일에서 볼 수 있어요")
        } else {
            Dialogs.note(
                activity,
                "내보내지 못했어요",
                "이 파일을 폰의 공용 폴더로 복사하지 못했어요. 저장 공간을 확인한 뒤 다시 시도해 주세요."
            )
        }
    }

    private fun menuForLocked(item: LockedFile) {
        var menu: AlertDialog? = null
        val items = listOf(
            "📂 열기" to { openLocked(item) },
            "📤 공유" to { shareLocked(item) },
            "📁 이동" to { moveFileFlow(item.name, item.name) },
            "✏️ 이름 바꾸기" to { renameLocked(item) },
            "🔓 잠금 풀기" to { unlockFile(item) },
            "🗑️ 삭제" to { confirmDeleteLocked(item) }
        )
        menu = actionMenu(shortTitle(item.name), items) { menu?.dismiss() }
    }

    // ---------------------------------------------------------------- 이름 바꾸기

    /** 공개 파일 이름 바꾸기 (요청 12). 다른 앱이 만든 파일은 안드로이드가 막습니다. */
    private fun renamePublic(file: DownloadedFile) {
        askRename(file.name) { name ->
            val oldKey = keyOf(file)
            if (DownloadsStore.rename(activity, file, name)) {
                val wanted = DownloadsStore.withExtension(file.name, name)
                DownloadLibrary.rekey(
                    activity,
                    DownloadLibrary.VAULT_PUBLIC,
                    oldKey,
                    wanted.lowercase() + "|" + file.size
                )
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

    /** 잠근 파일 이름 바꾸기 (요청 12). 앱 안 파일과 잠금 목록·폴더 갈피를 함께 바꿉니다. */
    private fun renameLocked(item: LockedFile) {
        askRename(item.name) { name ->
            val changed = LockedStore.rename(activity, item, name)
            if (changed != null) {
                DownloadLibrary.rekey(
                    activity,
                    DownloadLibrary.VAULT_LOCKED,
                    item.name,
                    changed
                )
                toast("이름을 바꿨어요")
                reload()
            } else {
                toast("이름을 바꾸지 못했어요")
            }
        }
    }

    /** 새 이름을 받는 작은 입력창. 확장자를 빼면 알려 주고 원래 것을 붙입니다. */
    private fun askRename(currentName: String, onApply: (String) -> Unit) {
        askName("✏️ 이름 바꾸기", currentName, "확장자(.mp4 등)를 빼면 원래 것을 붙입니다.", onApply)
    }

    private fun askName(
        title: String,
        current: String,
        note: String = "",
        onApply: (String) -> Unit
    ) {
        val input = EditText(activity).apply {
            setText(current)
            textSize = 15f
            setTextColor(Skin.text(activity))
            setHintTextColor(Skin.muted(activity))
            setSingleLine(true)
            setHint(if (current.isEmpty()) "이름" else "")
            background = Skin.stroked(Skin.pill(activity), Skin.divider(activity), 14, activity)
            setPadding(
                Skin.dp(activity, 12), Skin.dp(activity, 11),
                Skin.dp(activity, 12), Skin.dp(activity, 11)
            )
        }
        try {
            if (current.isNotEmpty()) {
                val base = current.substringBeforeLast('.', current)
                val end = if (title.contains("이름 바꾸기")) base.length else current.length
                input.setSelection(0, end)
            }
        } catch (t: Throwable) {
        }
        val dialog = Dialogs.show(
            activity,
            title,
            input,
            listOf(
                DlgButton("확인", DlgButton.Role.PRIMARY) {
                    val name = input.text?.toString()?.trim() ?: ""
                    if (name.isBlank()) toast("이름을 넣어 주세요") else onApply(name)
                },
                DlgButton("취소")
            ),
            if (note.isBlank()) null else note
        )
        focusInput(input, dialog)
    }

    /** 메뉴 제목에 쓰는 파일 이름 — 너무 길면 가운데를 줄입니다(v2.3.0, 요구사항 11). */
    private fun shortTitle(name: String): String =
        if (name.length <= 26) name else name.take(14) + "…" + name.takeLast(9)

    /** 줄을 길게 눌렀거나 ⋯ 를 눌렀을 때 뜨는 동작 목록. */
    private fun actionMenu(
        title: String,
        items: List<Pair<String, () -> Unit>>,
        dismissMenu: () -> Unit
    ): AlertDialog {
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        for ((index, item) in items.withIndex()) {
            if (index > 0) box.addView(divider())
            val row = TextView(activity).apply {
                // v2.3.0 (요구사항 11): 모든 줄을 같은 글자 크기·같은 높이로 그립니다.
                text = item.first
                textSize = 14.5f
                includeFontPadding = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                minHeight = Skin.dp(activity, 48)
                setTextColor(Skin.text(activity))
                setPadding(Skin.dp(activity, 6), Skin.dp(activity, 0), Skin.dp(activity, 6), Skin.dp(activity, 0))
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
            maxHeightFraction = 0.66f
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
                        try {
                            DownloadLibrary.moveFile(
                                activity,
                                DownloadLibrary.VAULT_PUBLIC,
                                keyOf(file),
                                ""
                            )
                        } catch (t: Throwable) {
                        }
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
        Dialogs.show(
            activity,
            "파일 삭제",
            null,
            listOf(
                DlgButton("삭제", DlgButton.Role.DANGER) {
                    if (LockedStore.delete(activity, item)) {
                        toast("지웠어요")
                        reload()
                    } else {
                        toast("지우지 못했어요")
                    }
                },
                DlgButton("취소")
            ),
            item.name + "\n\n잠근 파일을 지울까요? 되돌릴 수 없어요."
        )
    }

    // ---------------------------------------------------------------- 잠금 / 풀기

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

    private fun openLocked(item: LockedFile) {
        val file = LockedStore.asDownloadedFile(activity, item)
        if (file == null) {
            toast("파일을 찾지 못했어요")
            reload()
            return
        }
        // v2.0.0 (요청 6): 잠근 영상도 Download 폴더로 옮기지 않고 바로 앱 안에서 재생합니다.
        if (isVideo(item.name, item.mime)) {
            // v2.1.6: 잠근 영상은 🕒 최근 본 영상에 남기지 않습니다.
            openVideo(item.name, file.uri, secret = true)
            return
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

    private fun shareLocked(item: LockedFile) {
        val file = LockedStore.asDownloadedFile(activity, item)
        if (file == null) toast("파일을 찾지 못했어요") else sharePublic(file)
    }

    // ---------------------------------------------------------------- PIN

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

    // ---------------------------------------------------------------- 잔손질

    private fun chip(label: String, action: () -> Unit): TextView {
        return TextView(activity).apply {
            text = label
            textSize = 12f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Skin.text(activity))
            gravity = Gravity.CENTER
            background = Skin.rounded(Skin.pill(activity), 13, activity)
            setPadding(Skin.dp(activity, 10), Skin.dp(activity, 6), Skin.dp(activity, 10), Skin.dp(activity, 6))
            isClickable = true
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                rightMargin = Skin.dp(activity, 6)
            }
        }
    }

    private fun tab(label: String, action: () -> Unit): TextView {
        return TextView(activity).apply {
            text = label
            textSize = 12.5f
            setTextColor(Skin.muted(activity))
            gravity = Gravity.CENTER
            background = Skin.rounded(Skin.pill(activity), 14, activity)
            setPadding(Skin.dp(activity, 8), Skin.dp(activity, 8), Skin.dp(activity, 8), Skin.dp(activity, 8))
            isClickable = true
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = Skin.dp(activity, 6)
            }
        }
    }

    private fun sortLabel(): String = when (sort) {
        SORT_NAME -> "이름순"
        SORT_SIZE -> "크기순"
        else -> "최신순"
    }

    private fun divider(): View = View(activity).apply {
        setBackgroundColor(Skin.divider(activity))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
    }

    private fun toast(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }
}

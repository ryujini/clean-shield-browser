package com.ryujini.cleanshieldbrowser

/**
 * 여러 파일이 동시에 내려받아지는 모습을 한곳에 모아 두는 장부 (v2.1.7, 요구사항 3).
 *
 * [DownloadService] 가 파일마다 한 줄씩 적고 진행률을 고쳐 쓰며, 앱 안 다운로드 탐색기
 * ([DownloadsSheet])가 이 장부를 읽어 목록 맨 위에 "내려받는 중" 줄로 보여 줍니다.
 * 서비스와 화면이 서로를 모르게 하려고 따로 둔 파일입니다.
 */
object DownloadCenter {

    const val STATE_QUEUED = 0
    const val STATE_RUNNING = 1
    const val STATE_DONE = 2
    const val STATE_FAILED = 3

    /** 동시에 내려받는 파일 수의 한도 (요구사항 3: 3~4개). */
    const val MAX_PARALLEL_FILES = 4

    class Job(
        val id: Long,
        val url: String,
        var name: String,
        var state: Int = STATE_QUEUED,
        var bytes: Long = 0L,
        var total: Long = -1L,
        var note: String = "",
        val startedAt: Long = System.currentTimeMillis()
    ) {
        val percent: Int
            get() {
                if (total <= 0L) return if (state == STATE_DONE) 100 else 0
                return ((bytes * 100L) / total).toInt().coerceIn(0, 100)
            }

        fun isActive(): Boolean = state == STATE_QUEUED || state == STATE_RUNNING
    }

    private val lock = Any()
    private val jobs = LinkedHashMap<Long, Job>()
    private var sequence = 0L

    fun newJobId(): Long = System.currentTimeMillis() * 1000L + (synchronized(lock) { sequence++ % 1000L })

    fun add(job: Job) {
        synchronized(lock) {
            jobs[job.id] = job
            // 끝난 줄은 10개까지만 남겨 두어 목록이 끝없이 길어지지 않게 합니다.
            val finished = jobs.values.filter { !it.isActive() }.sortedBy { it.startedAt }
            val extra = finished.size - 10
            if (extra > 0) {
                for (old in finished.take(extra)) jobs.remove(old.id)
            }
        }
    }

    fun update(id: Long, bytes: Long? = null, total: Long? = null, note: String? = null) {
        synchronized(lock) {
            val job = jobs[id] ?: return
            if (bytes != null) job.bytes = bytes
            if (total != null) job.total = total
            if (note != null) job.note = note
            if (job.state != STATE_DONE && job.state != STATE_FAILED) job.state = STATE_RUNNING
        }
    }

    fun finish(id: Long, done: Boolean, note: String = "") {
        synchronized(lock) {
            val job = jobs[id] ?: return
            job.state = if (done) STATE_DONE else STATE_FAILED
            job.note = note
            if (done && job.total <= 0L) job.bytes = job.bytes.coerceAtLeast(0L)
        }
    }

    /** 지금 내려받는 중이거나 기다리는 파일들(최근 것부터). */
    fun active(): List<Job> {
        synchronized(lock) {
            return jobs.values.filter { it.isActive() }.sortedByDescending { it.startedAt }
        }
    }

    /** 끝난 파일까지 포함한 최근 목록(화면에서 "방금 마침"을 보여 줄 때 씁니다). */
    fun recent(): List<Job> {
        synchronized(lock) {
            return jobs.values.sortedByDescending { it.startedAt }.take(10)
        }
    }

    fun find(id: Long): Job? = synchronized(lock) { jobs[id] }

    fun activeCount(): Int = synchronized(lock) { jobs.values.count { it.isActive() } }

    /**
     * v2.3.0 (공통 요구사항 1): 외부 인터넷 연결을 끄면 하던 내려받기를 모두 멈춥니다.
     * 지금 내려받던 줄은 "멈춤"으로 표시해, 목록에서 왜 멈췄는지 볼 수 있게 합니다.
     */
    fun failActive(note: String) {
        synchronized(lock) {
            for (job in jobs.values) {
                if (job.isActive()) {
                    job.state = STATE_FAILED
                    job.note = note
                }
            }
        }
    }

    /** 화면에서 다 본 끝난 줄을 지웁니다. */
    fun clearFinished() {
        synchronized(lock) {
            val gone = jobs.values.filter { !it.isActive() }.map { it.id }
            for (id in gone) jobs.remove(id)
        }
    }

    /** 알림·목록에 쓰는 "12.3 MB / 27.0 MB (45%)" 모양의 글. */
    fun progressText(job: Job): String {
        if (job.state == STATE_QUEUED) return "기다리는 중"
        if (job.state == STATE_FAILED) return if (job.note.isBlank()) "실패" else job.note
        if (job.state == STATE_DONE) return "완료 · 앱 보관함에 저장했어요"
        val percent = job.percent
        return if (job.total > 0L) {
            DownloadsStore.formatSize(job.bytes) + " / " + DownloadsStore.formatSize(job.total) +
                " · " + percent + "%"
        } else {
            DownloadsStore.formatSize(job.bytes) + " 받는 중"
        }
    }
}

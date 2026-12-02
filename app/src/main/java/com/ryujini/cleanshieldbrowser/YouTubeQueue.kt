package com.ryujini.cleanshieldbrowser;

/**
 * 유튜브 로컬 대기열 (v2.3.0, 요구사항 1·2).
 *
 * 유튜브 앱의 "재생목록에 추가" 처럼, 지니브라우저 안에서만 쓰는 재생 순서표입니다.
 *  - [addNext]  : 지금 보는 영상이 끝나면 **바로 다음**으로 재생 (맨 앞에 넣기)
 *  - [addLast]  : 대기열 **맨 뒤**에 담아 두기
 *  - [poll]     : 자동 연속 재생이 다음 영상을 꺼내 갈 때
 *  - [moveUp]·[moveDown]·[removeAt]·[clear] : 대기열 창에서 순서 바꾸기·지우기·비우기
 *
 * 주소는 모두 `https://m.youtube.com/watch?v=<영상ID>` 로 맞춰 둡니다.
 * `youtu.be/<ID>`, `/shorts/<ID>`, `/live/<ID>`, `/embed/<ID>`, 재생목록(`&list=`)·
 * 시작 위치(`&t=`)가 붙은 주소도 모두 같은 영상 하나로 모입니다. 재생목록 파라미터를
 * 남겨 두면 유튜브가 제 멋대로 다음 영상으로 넘어가 대기열 순서와 어긋나기 때문입니다.
 *
 * 이 파일은 안드로이드 API 를 쓰지 않는 순수 Kotlin 이라 단위 테스트로 그대로 검증합니다.
 * 앱에서는 SharedPreferences 에 [encode] 한 글자를 적어 두고, 앱을 다시 열 때 [load] 로
 * 되살립니다.
 */
class YouTubeQueue(initial: List<Entry> = emptyList()) {

    /** 대기열 한 칸. */
    data class Entry(val videoId: String, val title: String, val url: String)

    /** 담기 결과. 같은 영상을 다시 담으면 새로 넣지 않고 자리만 옮깁니다. */
    enum class AddResult { ADDED, MOVED, FULL }

    /**
     * 대기열에 담을 수 있는 최대 개수.
     * 50개를 넘으면 유튜브 페이지를 오래 열어 둘수록 메모리(제목·주소)만 늘어나므로 막습니다.
     */
    companion object {
        const val MAX = 50

        /** 영상 ID 모양. 유튜브는 11자지만, 아주 옛 영상·짧은 ID 도 받도록 넉넉히 둡니다. */
        private val ID_PATTERN = Regex("^[A-Za-z0-9_-]{6,20}$")

        private val YT_HOSTS = listOf("youtube.com", "youtube-nocookie.com", "youtu.be")

        /** 영상 페이지 기본 주소 (모바일 화면이 가볍습니다). */
        const val WATCH_BASE = "https://m.youtube.com/watch?v="

        /** 제목이 비어 있을 때 대신 보여 줄 말. */
        const val NO_TITLE = "유튜브 영상"

        /**
         * 주소에서 영상 ID 만 꺼냅니다. 유튜브 영상이 아니면 null.
         *
         * @param base 상대 주소(`/watch?v=…`)일 때 기준이 되는 페이지 주소.
         */
        fun videoIdOf(raw: String?, base: String? = null): String? {
            val parts = split(raw, base) ?: return null
            val host = parts.host
            if (!isYouTubeHost(host)) return null
            val path = parts.path
            // youtu.be/<ID> — 첫 칸이 곧 영상 ID 입니다.
            if (host == "youtu.be" || host.endsWith(".youtu.be")) {
                val first = path.trim('/').substringBefore('/')
                return if (ID_PATTERN.matches(first)) first else null
            }
            if (path.startsWith("/watch")) {
                val v = queryParam(parts.query, "v")
                return if (v != null && ID_PATTERN.matches(v)) v else null
            }
            for (prefix in listOf("/shorts/", "/live/", "/embed/", "/v/")) {
                if (path.startsWith(prefix)) {
                    val id = path.removePrefix(prefix).substringBefore('/').substringBefore('?')
                    return if (ID_PATTERN.matches(id)) id else null
                }
            }
            return null
        }

        /** 영상 하나의 대기열 주소. */
        fun watchUrl(videoId: String): String = WATCH_BASE + videoId

        /** 유튜브 영상 주소인지. */
        fun isVideoUrl(raw: String?, base: String? = null): Boolean = videoIdOf(raw, base) != null

        /**
         * 주소·제목으로 대기열 칸을 만듭니다. 유튜브 영상이 아니면 null.
         * 제목은 한 줄로 다듬고 200자까지만 둡니다(대기열 창이 깨지지 않게).
         */
        fun entryFor(raw: String?, title: String?, base: String? = null): Entry? {
            val id = videoIdOf(raw, base) ?: return null
            return Entry(id, cleanTitle(title), watchUrl(id))
        }

        /** 페이지 주소가 유튜브 호스트인지 (임베드·쇼츠 포함). */
        fun isYouTubeHost(host: String): Boolean {
            val h = host.lowercase().removePrefix("www.")
            if (h.isEmpty()) return false
            for (good in YT_HOSTS) {
                if (h == good || h.endsWith("." + good)) return true
            }
            return false
        }

        /** 화면에 보여 줄 제목 다듬기. */
        fun cleanTitle(title: String?): String {
            val one = (title ?: "").replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')
                .replace(Regex("\\s+"), " ").trim()
            if (one.isEmpty()) return NO_TITLE
            return if (one.length > 200) one.substring(0, 200) else one
        }

        /**
         * 대기열을 글자 하나로 적어 둡니다 (SharedPreferences 저장용).
         * 한 칸을 `영상ID \t 제목 \t 주소` 한 줄로 쓰고, 제목 안의 탭·줄바꿈·역슬래시는
         * `\t`·`\n`·`\\` 로 바꿔 줄이 섞이지 않게 합니다.
         */
        fun encode(items: List<Entry>): String {
            val sb = StringBuilder()
            for (e in items) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(e.videoId).append('\t')
                sb.append(escape(e.title)).append('\t')
                sb.append(escape(e.url))
            }
            return sb.toString()
        }

        /** [encode] 로 적어 둔 글자를 되살립니다. 깨진 줄은 조용히 건너뜁니다. */
        fun decode(text: String?): List<Entry> {
            if (text.isNullOrBlank()) return emptyList()
            val out = ArrayList<Entry>()
            for (line in text.split('\n')) {
                if (line.isBlank()) continue
                val cells = line.split('\t')
                if (cells.size < 3) continue
                val id = cells[0].trim()
                if (!ID_PATTERN.matches(id)) continue
                val title = cleanTitle(unescape(cells[1]))
                val url = unescape(cells[2])
                out.add(Entry(id, title, if (url.startsWith("http")) url else watchUrl(id)))
                if (out.size >= MAX) break
            }
            return out
        }

        private fun escape(text: String): String = text
            .replace("\\", "\\\\")
            .replace("\t", "\\t")
            .replace("\n", "\\n")
            .replace("\r", "\\r")

        private fun unescape(text: String): String {
            val sb = StringBuilder(text.length)
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '\\' && i + 1 < text.length) {
                    when (text[i + 1]) {
                        't' -> { sb.append('\t'); i += 2; continue }
                        'n' -> { sb.append('\n'); i += 2; continue }
                        'r' -> { sb.append('\r'); i += 2; continue }
                        '\\' -> { sb.append('\\'); i += 2; continue }
                    }
                }
                sb.append(c)
                i++
            }
            return sb.toString()
        }

        /** 주소를 (호스트, 경로, 물음표 뒤) 로 나눕니다. 스킴이 없거나 상대 주소도 받습니다. */
        private fun split(raw: String?, base: String?): Parts? {
            var s = (raw ?: "").trim()
            if (s.isEmpty()) return null
            // 줄바꿈·공백이 섞여 들어온 주소를 정리합니다.
            s = s.replace(Regex("[\\r\\n\\t ]"), "")
            if (s.startsWith("//")) {
                s = "https:" + s
            } else if (!s.contains("://")) {
                if (s.startsWith("/")) {
                    val baseHost = base?.let { hostOf(it) }
                    val host = if (baseHost.isNullOrEmpty()) "m.youtube.com" else baseHost
                    s = "https://" + host + s
                } else {
                    s = "https://" + s
                }
            }
            val schemeEnd = s.indexOf("://")
            if (schemeEnd <= 0) return null
            val scheme = s.substring(0, schemeEnd).lowercase()
            if (scheme != "http" && scheme != "https") return null
            var rest = s.substring(schemeEnd + 3)
            // 사용자 정보(user@) 는 버립니다.
            val slash = rest.indexOf('/')
            val hostPart = if (slash >= 0) rest.substring(0, slash) else rest
            rest = if (slash >= 0) rest.substring(slash) else "/"
            val at = hostPart.lastIndexOf('@')
            var host = if (at >= 0) hostPart.substring(at + 1) else hostPart
            host = host.substringBefore(':').lowercase()
            if (host.isEmpty()) return null
            val hash = rest.indexOf('#')
            if (hash >= 0) rest = rest.substring(0, hash)
            val q = rest.indexOf('?')
            val path = if (q >= 0) rest.substring(0, q) else rest
            val query = if (q >= 0) rest.substring(q + 1) else ""
            return Parts(host, path, query)
        }

        private fun hostOf(raw: String): String = split(raw, null)?.host ?: ""

        /** `a=1&b=2` 에서 이름 하나의 값(없으면 null). 값은 퍼센트 디코딩합니다. */
        private fun queryParam(query: String, name: String): String? {
            if (query.isEmpty()) return null
            for (pair in query.split('&')) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                if (!pair.substring(0, eq).equals(name, true)) continue
                return percentDecode(pair.substring(eq + 1))
            }
            return null
        }

        private fun percentDecode(text: String): String {
            if (!text.contains('%')) return text
            return try {
                java.net.URLDecoder.decode(text, "UTF-8")
            } catch (t: Throwable) {
                text
            }
        }

        private data class Parts(val host: String, val path: String, val query: String)
    }

    private val items = ArrayList<Entry>()

    init {
        for (e in initial) {
            if (items.size >= MAX) break
            if (items.any { it.videoId == e.videoId }) continue
            items.add(e)
        }
    }

    /** 지금 담겨 있는 순서 그대로의 사본. */
    fun snapshot(): List<Entry> = ArrayList(items)

    fun size(): Int = items.size

    fun isEmpty(): Boolean = items.isEmpty()

    /** 대기열 맨 앞(다음에 재생할 영상). */
    fun peek(): Entry? = items.firstOrNull()

    /** 맨 앞에 넣어 "지금 영상이 끝나면 바로 다음" 으로 만듭니다. */
    fun addNext(entry: Entry): AddResult = insert(entry, 0)

    /** 맨 뒤에 담습니다. */
    fun addLast(entry: Entry): AddResult = insert(entry, items.size)

    private fun insert(entry: Entry, index: Int): AddResult {
        val existing = items.indexOfFirst { it.videoId == entry.videoId }
        if (existing >= 0) {
            // 이미 있던 영상이면 새로 늘리지 않고 자리만 옮깁니다(제목·주소는 새것으로).
            items.removeAt(existing)
            val target = (if (index > existing) index - 1 else index).coerceIn(0, items.size)
            items.add(target, entry)
            return AddResult.MOVED
        }
        if (items.size >= MAX) return AddResult.FULL
        items.add(index.coerceIn(0, items.size), entry)
        return AddResult.ADDED
    }

    /** 맨 앞 영상을 꺼냅니다(자동 연속 재생이 씁니다). */
    fun poll(): Entry? = if (items.isEmpty()) null else items.removeAt(0)

    /** 자동 연속 재생 직전: 방금 끝난 영상이 대기열 맨 앞에 있으면 재생하지 않고 걸러 냅니다. */
    fun skipEnded(videoId: String?): Int {
        if (videoId.isNullOrEmpty()) return 0
        var removed = 0
        while (items.isNotEmpty() && items[0].videoId == videoId) {
            items.removeAt(0)
            removed++
        }
        return removed
    }

    fun removeAt(index: Int): Entry? =
        if (index in items.indices) items.removeAt(index) else null

    fun removeVideoId(videoId: String): Boolean = items.removeAll { it.videoId == videoId }

    /** [from] 번째를 [to] 번째 자리로 옮깁니다(순서 바꾸기). */
    fun move(from: Int, to: Int): Boolean {
        if (from !in items.indices || to !in items.indices || from == to) return false
        val item = items.removeAt(from)
        items.add(to, item)
        return true
    }

    /** 한 칸 위로. */
    fun moveUp(index: Int): Boolean = move(index, index - 1)

    /** 한 칸 아래로. */
    fun moveDown(index: Int): Boolean = move(index, index + 1)

    fun clear() {
        items.clear()
    }

    /** SharedPreferences 에 적어 둘 글자. */
    fun encode(): String = encode(items)
}

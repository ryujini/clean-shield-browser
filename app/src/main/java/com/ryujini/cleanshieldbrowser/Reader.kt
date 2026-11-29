package com.ryujini.cleanshieldbrowser

/**
 * 🔊 읽어 주기용 본문 요약 (v1.3.0).
 *
 * 페이지 전체를 그대로 읽으면 메뉴·광고 문구까지 줄줄 읽게 되므로, 본문 문장마다
 * (1) 글에서의 위치, (2) 자주 나오는 낱말을 얼마나 담고 있는지, (3) 문장 길이로 점수를 매겨
 * 상위 4~6문장만 골라 원래 순서대로 이어 붙입니다. 서버도 API 키도 쓰지 않고 기기 안에서만
 * 계산합니다(추출 요약이라 없는 내용을 지어내지 않습니다).
 */
object Reader {

    private val SENTENCE_SPLIT = Regex("(?<=[.!?。！？…])\\s+")

    private val STOPWORDS = hashSetOf(
        "그리고", "그러나", "하지만", "그래서", "또한", "이런", "저런", "그런", "하는", "있다",
        "있습니다", "합니다", "했습니다", "입니다", "에서", "으로", "에게", "부터", "까지", "보다",
        "처럼", "만큼", "이것", "저것", "그것", "때문", "경우", "대한", "대해", "위해", "통해",
        "따라", "라고", "라는", "면서", "라고요", "그리고요", "관련", "기자", "사진", "제공",
        "무단", "전재", "재배포", "금지", "구독", "좋아요", "댓글", "공유", "알림", "로그인",
        "the", "and", "for", "that", "with", "this", "from", "have", "has", "was", "were",
        "are", "you", "your", "his", "her", "its", "they", "them", "there", "here", "but",
        "not", "all", "will", "would", "can", "could", "should", "about", "into", "than",
        "then", "when", "what", "which", "also", "more", "most", "some", "such", "been",
        "was", "said", "says", "after", "before", "over", "under", "just", "like", "how"
    )

    fun sentenceCount(text: String): Int = sentences(text).size

    /**
     * 짧은 글은 요약하지 않고 그대로 읽는 기준 (v1.6.0).
     *
     * 판 글은 대개 1,500~2,500자에 짧은 줄이 30개 안팎입니다. 기사(긴 문단 30~60개)와
     * 구분하려고 "글자 수" 뿐 아니라 "줄 수와 한 줄 평균 길이"도 함께 봅니다.
     */
    private const val SHORT_CHARS = 1500
    private const val SHORT_LINES = 40
    private const val SHORT_LINE_AVERAGE = 80

    /**
     * 읽어 주기에 넘길 글 (v1.6.0).
     *
     * 판 같은 커뮤니티 글을 4~6문장으로 잘라 읽으면 문맥이 끊겨서 무슨 말인지 알 수 없습니다.
     * 그래서 짧은 글(1,500자 이하, 또는 40줄 이하이면서 한 줄이 짧은 줄글)은 정리한 본문을
     * 그대로 읽고, 긴 기사만 예전처럼 추출 요약합니다.
     */
    fun forReading(text: String, maxSentences: Int = 5): String {
        val cleaned = normalize(text)
        if (cleaned.isEmpty()) return ""
        if (isShort(cleaned)) return wholeForSpeech(cleaned)
        return summarize(cleaned, maxSentences)
    }

    /** 요약하지 않고 읽을 만한 길이인지. */
    fun isShort(text: String): Boolean {
        if (text.length <= SHORT_CHARS) return true
        val lines = text.split(Regex("\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return true
        if (lines.size > SHORT_LINES) return false
        val average = lines.sumOf { it.length }.toDouble() / lines.size
        // 줄은 적은데 한 줄이 아주 길면 기사이므로 요약 대상입니다.
        return average < SHORT_LINE_AVERAGE
    }

    /** 여러 줄로 된 짧은 글을 읽기 좋게 한 덩어리로 잇습니다(문단 사이만 띄웁니다). */
    private fun wholeForSpeech(text: String): String {
        val builder = StringBuilder()
        for (line in text.split(Regex("\\n+"))) {
            val piece = line.trim()
            if (piece.isEmpty()) continue
            if (builder.isNotEmpty()) builder.append(' ')
            builder.append(piece)
            if (builder.length >= 4000) break
        }
        return builder.toString().trim()
    }

    /** 줄바꿈은 살리되 공백·빈 줄을 정리합니다. */
    private fun normalize(text: String): String {
        return text
            .replace("\u00a0", " ")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    /** 문장 단위로 나눕니다. 줄바꿈은 문장 경계로 보고, 너무 짧은 토막은 버립니다. */
    fun sentences(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<String>()
        for (block in text.split(Regex("\\n+"))) {
            val line = block.trim()
            if (line.isEmpty()) continue
            for (part in line.split(SENTENCE_SPLIT)) {
                val sentence = part.trim()
                if (sentence.length < 8) continue
                out.add(sentence)
            }
        }
        return out
    }

    /**
     * 추출 요약: 점수가 높은 문장을 [maxSentences]개까지 고른 뒤, 읽을 때 자연스럽도록
     * 원래 순서대로 다시 정렬해 한 덩어리로 돌려줍니다.
     */
    fun summarize(text: String, maxSentences: Int = 5): String {
        val sents = sentences(text)
        if (sents.isEmpty()) return ""
        if (sents.size <= 2) return sents.joinToString(" ")

        val freq = HashMap<String, Int>()
        for (sentence in sents) {
            for (word in words(sentence)) {
                freq[word] = (freq[word] ?: 0) + 1
            }
        }
        val maxFreq = freq.values.maxOrNull() ?: 1

        val scores = ArrayList<Pair<Int, Double>>(sents.size)
        for ((index, sentence) in sents.withIndex()) {
            val tokens = words(sentence)
            var keyword = 0.0
            if (tokens.isNotEmpty()) {
                var sum = 0.0
                for (word in tokens) sum += (freq[word] ?: 0).toDouble() / maxFreq
                keyword = sum / tokens.size
            }
            val position = when {
                index == 0 -> 1.0
                index < 3 -> 0.65
                index < maxOf(3, sents.size / 5) -> 0.4
                index >= sents.size - 2 -> 0.15
                else -> 0.0
            }
            val length = when {
                sentence.length < 18 -> -0.45
                sentence.length in 25..160 -> 0.3
                sentence.length > 260 -> -0.3
                else -> 0.0
            }
            scores.add(index to (keyword * 1.7 + position + length))
        }

        val wanted = if (sents.size <= 3) sents.size else maxOf(3, sents.size / 4)
        val take = Math.min(maxSentences, wanted)
        val picked = scores.sortedByDescending { it.second }
            .take(take)
            .map { it.first }
            .sorted()

        val out = StringBuilder()
        for (index in picked) {
            val sentence = sents[index]
            if (out.isNotEmpty() && out.length + sentence.length > 900) break
            if (out.isNotEmpty()) out.append(' ')
            out.append(sentence)
        }
        return out.toString().trim()
    }

    /** 낱말 단위로 쪼개고 불용어를 뺍니다. 한글·영문 모두 같은 규칙으로 셉니다. */
    private fun words(sentence: String): List<String> {
        val out = ArrayList<String>(16)
        for (match in Regex("[\\p{L}\\p{N}]{2,}").findAll(sentence.lowercase())) {
            val word = match.value
            if (word.length < 2) continue
            if (STOPWORDS.contains(word)) continue
            out.add(word)
        }
        return out
    }
}

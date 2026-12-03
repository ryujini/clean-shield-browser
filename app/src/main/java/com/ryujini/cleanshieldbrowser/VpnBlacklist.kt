package com.ryujini.cleanshieldbrowser

import android.content.Context

/**
 * 방금 느렸거나 붙지 못해 갈아탄 서버를 **한동안 다시 고르지 않기** 위한 기억 (v2.3.3).
 *
 * 자동 전환은 35초마다 실측 속도를 보고 느리면 더 빠른 서버로 옮깁니다. 그런데 목록의 숫자만
 * 좋아 보이는 같은 서버를 곧바로 다시 고르면 "갈아탐 ↔ 되돌아감"을 반복하며 화면과 인터넷이
 * 계속 끊깁니다. 그래서 갈아탄 서버의 IP 를 [FORGET_MS] 동안 후보에서 뺍니다.
 *
 * 저장 모양은 `아이피:끝나는시각` 을 줄로 이어 붙인 글자입니다. 순수 계산은 기기 없이
 * 단위 테스트로 고정하고, 저장·읽기만 [remember]·[blocked] 가 맡습니다.
 */
object VpnBlacklist {

    /** 다시 고르지 않는 시간 (10분). */
    const val FORGET_MS = 10 * 60_000L

    /** Preference 열쇠. */
    const val PREF = "vpn_blocked_servers"

    /** `아이피:끝시각` 글을 풀어, 아직 살아 있는 것만 돌려줍니다. */
    fun parse(text: String?, now: Long): Map<String, Long> {
        if (text.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, Long>()
        for (line in text.split('\n')) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val at = trimmed.lastIndexOf(':')
            if (at <= 0) continue
            val ip = trimmed.substring(0, at).trim()
            val until = trimmed.substring(at + 1).trim().toLongOrNull() ?: continue
            if (ip.isEmpty() || until <= now) continue
            val before = out[ip]
            if (before == null || until > before) out[ip] = until
        }
        return out
    }

    /** 살아 있는 것만 다시 글자로. */
    fun encode(map: Map<String, Long>): String =
        map.entries.joinToString("\n") { it.key + ":" + it.value }

    /** [ip] 를 [now] 부터 [FORGET_MS] 동안 후보에서 뺍니다. 새 글자를 돌려줍니다. */
    fun remember(text: String?, ip: String, now: Long): String {
        if (ip.isBlank()) return encode(parse(text, now))
        val map = LinkedHashMap(parse(text, now))
        map[ip] = now + FORGET_MS
        return encode(map)
    }

    /** 지금 후보에서 뺄 아이피들. */
    fun blocked(text: String?, now: Long): Set<String> = parse(text, now).keys

    // ------------------------------------------------------------------ 저장

    fun load(context: Context?): String {
        if (context == null) return ""
        return try {
            context.getSharedPreferences(NetGate.PREFS, Context.MODE_PRIVATE)
                .getString(PREF, "") ?: ""
        } catch (t: Throwable) {
            ""
        }
    }

    /** [ip] 를 기억해 두고, 지금 후보에서 뺄 아이피들을 돌려줍니다. */
    fun remember(context: Context?, ip: String, now: Long = System.currentTimeMillis()): Set<String> {
        if (context == null) return emptySet()
        val app = context.applicationContext
        val next = remember(load(app), ip, now)
        try {
            app.getSharedPreferences(NetGate.PREFS, Context.MODE_PRIVATE)
                .edit().putString(PREF, next).apply()
        } catch (t: Throwable) {
        }
        return parse(next, now).keys
    }

    fun blocked(context: Context?, now: Long = System.currentTimeMillis()): Set<String> {
        if (context == null) return emptySet()
        return blocked(load(context), now)
    }
}

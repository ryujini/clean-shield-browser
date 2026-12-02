package com.ryujini.cleanshieldbrowser

import android.content.Context

/**
 * ✨ AI 모델 선택 (v2.3.0, 지니브라우저 요구사항 1).
 *
 * 설정에서 두 가지만 고릅니다.
 *  1. **기본** — 앱에 들어 있는 무료 AI(Pollinations `openai-fast`). 열쇠가 필요 없습니다.
 *  2. **제미나이 API** — 사용자가 넣은 Gemini API 키로 답합니다. 키를 비워 두면 앱에 심어 둔
 *     개발자 키(`BuildConfig.GEMINI_API_KEY`, GitHub Secret `GEMINI_API_KEY`)로 대신 답합니다.
 *
 * v2.2.5 까지는 앱 안에 온디바이스 모델(Qwen2.5-1.5B, 1.6GB)을 내려받아 쓰는 길도 있었지만,
 * 작은 폰에서 느리고 무거워 v2.3.0 에서 **온디바이스 길을 통째로 걷어 냈습니다**(요구사항 1).
 * 그 자리에 이 두 갈래만 남겼습니다.
 */
object AiSettings {

    /** 1번: 앱에 들어 있는 무료 AI. */
    const val MODE_BASIC = "basic"

    /** 2번: Gemini API (사용자 키 → 없으면 앱에 심은 개발자 키). */
    const val MODE_GEMINI = "gemini"

    const val PREF_MODE = "ai_model_mode"
    const val PREF_USER_KEY = "gemini_user_key"

    /** 무료 AI 가 쓰는 모델 이름 (Pollinations). */
    const val BASIC_MODEL = "openai-fast"

    fun mode(context: Context?): String {
        if (context == null) return MODE_BASIC
        val saved = try {
            context.getSharedPreferences(NetGate.PREFS, Context.MODE_PRIVATE)
                .getString(PREF_MODE, MODE_BASIC)
        } catch (t: Throwable) {
            MODE_BASIC
        }
        return if (saved == MODE_GEMINI) MODE_GEMINI else MODE_BASIC
    }

    fun setMode(context: Context?, mode: String) {
        if (context == null) return
        try {
            context.getSharedPreferences(NetGate.PREFS, Context.MODE_PRIVATE).edit()
                .putString(PREF_MODE, if (mode == MODE_GEMINI) MODE_GEMINI else MODE_BASIC)
                .apply()
        } catch (t: Throwable) {
        }
    }

    /** 사용자가 직접 넣은 Gemini API 키 (없으면 빈 문자열). */
    fun userKey(context: Context?): String {
        if (context == null) return ""
        return try {
            context.getSharedPreferences(NetGate.PREFS, Context.MODE_PRIVATE)
                .getString(PREF_USER_KEY, "")?.trim().orEmpty()
        } catch (t: Throwable) {
            ""
        }
    }

    fun setUserKey(context: Context?, key: String) {
        if (context == null) return
        try {
            context.getSharedPreferences(NetGate.PREFS, Context.MODE_PRIVATE).edit()
                .putString(PREF_USER_KEY, key.trim())
                .apply()
        } catch (t: Throwable) {
        }
    }

    /** 앱에 심어 둔 개발자 키 (`BuildConfig.GEMINI_API_KEY`, 비어 있을 수 있음). */
    fun builtInKey(): String {
        return try {
            BuildConfig.GEMINI_API_KEY.trim()
        } catch (t: Throwable) {
            ""
        }
    }

    /**
     * 지금 쓸 Gemini 키. 사용자 키가 있으면 그것, 비어 있으면 앱에 심은 개발자 키입니다.
     * 둘 다 없으면 빈 문자열입니다(그때는 "열쇠가 없다"고 안내합니다).
     */
    fun geminiKey(context: Context?): String {
        val mine = userKey(context)
        if (mine.isNotBlank()) return mine
        return builtInKey()
    }

    /** Gemini 를 쓸 수 있는 상태인지 (키가 하나라도 있는지). */
    fun geminiReady(context: Context?): Boolean = geminiKey(context).isNotBlank()

    /** 키를 보여 줄 때 가운데를 가립니다 (`AIza…7f9c`). */
    fun maskedKey(key: String): String {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return "없음"
        if (trimmed.length <= 8) return "••••"
        return trimmed.substring(0, 4) + "…" + trimmed.substring(trimmed.length - 4)
    }

    /** 설정 줄에 보여 줄 이름. */
    fun label(context: Context?): String =
        if (mode(context) == MODE_GEMINI) "제미나이 API" else "기본"

    /** 지금 고른 갈래에서 실제로 쓰는 모델 이름. */
    fun modelFor(context: Context?): String =
        if (mode(context) == MODE_GEMINI && geminiReady(context)) {
            GEMINI_MODEL
        } else {
            BASIC_MODEL
        }

    /** 제미나이 API 로 답할 때 쓰는 모델. */
    const val GEMINI_MODEL = "gemini-3.5-flash-lite"

    /** 대화창이 붙이는 말. */
    fun greeting(context: Context?): String = when {
        mode(context) == MODE_GEMINI && geminiReady(context) ->
            "안녕하세요, 지니 AI예요. 제미나이 API 로 답해 드려요. 무엇이든 물어보세요."
        mode(context) == MODE_GEMINI ->
            "안녕하세요, 지니 AI예요. 제미나이 API 키가 비어 있어 기본 AI 로 답해 드려요."
        else -> "안녕하세요, 지니 AI예요. 무엇이든 물어보세요."
    }
}

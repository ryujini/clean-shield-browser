package com.ryujini.cleanshieldbrowser

import android.app.Activity
import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 내려받는 글꼴 (v1.7.0).
 *
 * 앱에 넣어 둔 글꼴 4종 말고도 무료 한글 글꼴을 고를 수 있게 하려면 글꼴 파일이 필요한데,
 * 12종을 모두 APK 에 넣으면 앱이 40MB 넘게 커집니다. 그래서 고른 글꼴만 한 번 내려받아
 * filesDir/fonts 에 저장하고 그 뒤로는 인터넷 없이 씁니다.
 */
object FontStore {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    /**
     * 글꼴 하나를 내려받습니다. 결과는 (성공 여부, 실패 이유) 로 돌려줍니다.
     * 받은 파일이 글꼴 파일이 맞는지 첫 4바이트로 확인하고, 아니면 지웁니다.
     */
    fun download(activity: Activity, def: Skin.FontDef, onDone: (Boolean, String?) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        val url = def.url
        val name = def.fileName
        if (url == null || name == null) {
            handler.post { onDone(false, "이 글꼴은 내려받을 수 없어요") }
            return
        }
        Thread {
            var ok = false
            var error: String? = null
            try {
                val request = Request.Builder().url(url).header("User-Agent", "JiniBrowser").build()
                client.newCall(request).execute().use { response ->
                    val body = response.body
                    if (!response.isSuccessful || body == null) {
                        error = "글꼴을 받지 못했어요 (오류 " + response.code + ")"
                    } else {
                        val dir = Skin.fontDir(activity)
                        val temp = File(dir, name + ".part")
                        body.byteStream().use { input ->
                            temp.outputStream().use { output ->
                                input.copyTo(output, 128 * 1024)
                            }
                        }
                        if (!looksLikeFont(temp)) {
                            try {
                                temp.delete()
                            } catch (t: Throwable) {
                            }
                            error = "받은 파일이 글꼴 파일이 아니에요"
                        } else {
                            val target = File(dir, name)
                            try {
                                if (target.exists()) target.delete()
                            } catch (t: Throwable) {
                            }
                            ok = temp.renameTo(target)
                            if (!ok) {
                                // 이름 바꾸기가 막히는 기기에서는 그냥 복사합니다.
                                try {
                                    temp.copyTo(target, overwrite = true)
                                    temp.delete()
                                    ok = true
                                } catch (t: Throwable) {
                                    error = "글꼴을 저장하지 못했어요"
                                }
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                error = "인터넷 연결을 확인해 주세요. (" + t.javaClass.simpleName + ")"
            }
            if (ok) Skin.clearTypefaceCache()
            handler.post { onDone(ok, error) }
        }.start()
    }

    /** 트루타입(00010000) · 오픈타입(OTTO) · WOFF(wOFF) 첫 4바이트인지 확인합니다. */
    private fun looksLikeFont(file: File): Boolean {
        if (!file.isFile || file.length() < 1024) return false
        return try {
            val head = ByteArray(4)
            file.inputStream().use { it.read(head) }
            val text = String(head, Charsets.ISO_8859_1)
            text == "OTTO" || text == "wOFF" || text == "ttcf" ||
                (head[0].toInt() == 0 && head[1].toInt() == 1 && head[2].toInt() == 0 && head[3].toInt() == 0)
        } catch (t: Throwable) {
            false
        }
    }

    /** 내려받은 글꼴을 모두 지웁니다(저장 공간을 비울 때). */
    fun clearAll(activity: Activity) {
        try {
            for (file in Skin.fontDir(activity).listFiles() ?: emptyArray()) {
                try {
                    file.delete()
                } catch (t: Throwable) {
                }
            }
            Skin.clearTypefaceCache()
        } catch (t: Throwable) {
        }
    }
}
